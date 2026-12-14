package com.alechilles.patchwork.engine;

import java.util.Objects;

/**
 * Sanitized description of one successful patch mutation.
 *
 * <p>{@code addressedPath} is the Path the operation's author wrote. Operations that select an array
 * entry by content (Insert, the matching operations, Wrap with Match) still reach that array through
 * it. It is empty for the document root and for effects created without one.</p>
 *
 * <p>Effects deliberately carry only a stable fingerprint of the value.  The
 * patched value itself remains in the candidate JSON and never crosses the
 * diagnostics boundary.</p>
 */
public record MutationEffect(
        String target,
        String patchId,
        String sourcePackId,
        String operationId,
        long operationOrder,
        String path,
        Kind kind,
        String valueFingerprint,
        String addressedPath) {

    /** Marker used for removals, for which there is no resulting JSON value. */
    public static final String REMOVED = "removed";

    public MutationEffect {
        target = Objects.requireNonNull(target, "target");
        patchId = Objects.requireNonNull(patchId, "patchId");
        sourcePackId = Objects.requireNonNull(sourcePackId, "sourcePackId");
        operationId = Objects.requireNonNull(operationId, "operationId");
        path = Objects.requireNonNull(path, "path");
        kind = Objects.requireNonNull(kind, "kind");
        valueFingerprint = Objects.requireNonNull(valueFingerprint, "valueFingerprint");
        addressedPath = Objects.requireNonNull(addressedPath, "addressedPath");
    }

    /** Creates an effect without a written Path, which conflict analysis never treats as possibly misdirected. */
    public MutationEffect(String target, String patchId, String sourcePackId, String operationId, long operationOrder,
                          String path, Kind kind, String valueFingerprint) {
        this(target, patchId, sourcePackId, operationId, operationOrder, path, kind, valueFingerprint, "");
    }

    /** Returns whether the effect carries the Path its operation's author wrote. */
    public boolean pathAddressed() {
        return !addressedPath.isEmpty();
    }

    /** Kind of state change represented by an effect. */
    public enum Kind {
        WRITE,
        ARRAY_MEMBERSHIP,
        ARRAY_ORDER,
        /** The value at the path was kept and nested inside a new parent value. */
        WRAP
    }
}
