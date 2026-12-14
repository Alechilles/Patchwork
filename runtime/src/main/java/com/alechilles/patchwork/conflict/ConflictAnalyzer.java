package com.alechilles.patchwork.conflict;

import com.alechilles.patchwork.engine.MutationEffect;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/** Pure incremental overlap classifier for one target generation fold. */
public final class ConflictAnalyzer {
    /** Compares a candidate definition's successful effects with prior accepted effects. */
    public Analysis analyze(List<MutationEffect> priorAccepted,
                            List<MutationEffect> candidate,
                            ConflictPolicy policy) {
        Objects.requireNonNull(priorAccepted, "priorAccepted");
        Objects.requireNonNull(candidate, "candidate");
        policy = Objects.requireNonNull(policy, "policy");

        List<ConflictRecord> conflicts = new ArrayList<>();
        Set<String> movedPairs = new HashSet<>();
        for (MutationEffect later : candidate) {
            for (MutationEffect earlier : priorAccepted) {
                if (sameDefinition(earlier, later) || !earlier.target().equals(later.target())) continue;
                if (sameEffectKey(earlier, later)) conflicts.add(ConflictRecord.from(earlier, later));
                // One row per pair of operations: a later operation can record many leaf writes under one Path.
                if (movesTarget(earlier, later) && movedPairs.add(operationKey(earlier) + "|" + operationKey(later))) {
                    conflicts.add(ConflictRecord.movedTarget(earlier, later));
                }
            }
        }
        ConflictReport sorted = new ConflictReport(conflicts);
        // Moved-target rows are warnings: they never reject, so packs that use Reject apply as before.
        boolean blocking = sorted.records().stream()
                .anyMatch(row -> row.classification() != ConflictRecord.Classification.MOVED_TARGET);
        return switch (policy) {
            case REPORT -> new Analysis(join(priorAccepted, candidate), sorted.records(), false);
            case ALLOW -> new Analysis(join(priorAccepted, candidate), List.of(), false);
            case REJECT -> new Analysis(List.copyOf(priorAccepted), sorted.records(), blocking);
        };
    }

    /**
     * Returns whether a later operation's written Path reaches a value the earlier change wrapped, or runs through
     * an index of an array whose entries the earlier change added, removed, or reordered. In either case the Path
     * may no longer reach the value its author meant.
     */
    private static boolean movesTarget(MutationEffect earlier, MutationEffect later) {
        if (!later.pathAddressed()) return false;
        String path = later.addressedPath();
        // A later Merge, Replace, or Remove at the wrapped path itself changes or discards the wrapper.
        // Two wraps of one path already share a wrap row.
        if (earlier.kind() == MutationEffect.Kind.WRAP && path.equals(earlier.path())) {
            return later.kind() != MutationEffect.Kind.WRAP;
        }
        String prefix = earlier.path() + "/";
        if (!path.startsWith(prefix)) return false;
        return switch (earlier.kind()) {
            case WRAP -> true;
            case ARRAY_MEMBERSHIP, ARRAY_ORDER -> {
                String rest = path.substring(prefix.length());
                int end = rest.indexOf('/');
                String token = end < 0 ? rest : rest.substring(0, end);
                yield !token.isEmpty() && token.chars().allMatch(Character::isDigit);
            }
            case WRITE -> false;
        };
    }

    private static String operationKey(MutationEffect effect) {
        return effect.sourcePackId() + "\u0000" + effect.patchId() + "\u0000" + effect.operationOrder();
    }

    private static boolean sameEffectKey(MutationEffect left, MutationEffect right) {
        return left.target().equals(right.target())
                && left.path().equals(right.path())
                && left.kind() == right.kind();
    }

    private static boolean sameDefinition(MutationEffect left, MutationEffect right) {
        return left.sourcePackId().equals(right.sourcePackId())
                && left.patchId().equals(right.patchId());
    }

    private static List<MutationEffect> join(List<MutationEffect> prior, List<MutationEffect> candidate) {
        List<MutationEffect> accepted = new ArrayList<>(prior.size() + candidate.size());
        accepted.addAll(prior);
        accepted.addAll(candidate);
        return List.copyOf(accepted);
    }

    /** Result of one policy-aware candidate comparison. */
    public record Analysis(List<MutationEffect> acceptedEffects,
                           List<ConflictRecord> conflicts,
                           boolean rejected) {
        public Analysis {
            acceptedEffects = List.copyOf(acceptedEffects);
            conflicts = List.copyOf(conflicts);
        }
    }
}
