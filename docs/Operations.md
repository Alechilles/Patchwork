# Patchwork Operations

## Commands and permission

The elected runtime registers one command tree:

```text
/patchwork status
/patchwork reload
/patchwork conflicts [target]
/patchwork selftest
```

All commands require `patchwork.admin` and default to the `hytale:Admin` group. Passive copies do not register commands.

Patchwork 1.4.1 also contributes an independent hosted Beacon project. It records
uncaught exception crash reports and anonymous aggregate stats only when that project is enabled
by server-owner consent. Telemetry exceptions are swallowed after a bounded warning and do not
alter command, generation, publish, or reload results. Contributed projects are hosted-only;
same-ID fallback promotion requires a server restart.

## Authoring contract

The portable authoring kits are shipped at `docs/authoring-kit/neutral/` and `docs/authoring-kit/v2/` in the Patchwork source distribution:

- the neutral schema closes marker-free definition, operation, and condition descriptors while leaving JSON data containers opaque;
- neutral `capabilities.json` advertises matching, exact cross-asset merge, and `Wrap` operations alongside the existing operations;
- neutral definitions expose `ConflictPolicy` choices `Report`, `Allow`, and `Reject`;
- the versioned kit preserves explicit format-2 compatibility and the exact `TargetProvidedBy` condition; and
- runtime conformance corpora live under `runtime/src/test/resources/authoring-kit/neutral/` and `runtime/src/test/resources/authoring-kit/v2/`.

There is no built-in macro descriptor version. Macro option schemas remain host-provider data; a provider may publish descriptors below `Server/Patchwork/Authoring/Macros/**/*.json`.

## Matching object operations

`MergeMatching` selects object entries in an array using `Match` and deep-merges `Value` into each selected entry. `MatchPolicy` defaults to `ExactlyOne`; use `First`, `Last`, or `All` when a different cardinality is intended.

`UpsertMatching` uses the same object matcher and merge behavior, but inserts exactly one `Value` object when there is no match. `Position` defaults to `End`; `Before` and `After` require `Find`, which is resolved against the array snapshot taken before the operation. Both operations are available in marker-free neutral definitions and require object `Value` data.

```json
{"Op":"MergeMatching","Path":"/Rows","Match":{"Id":"a"},"Value":{"Enabled":true}}
```

```json
{"Op":"UpsertMatching","Path":"/Rows","Match":{"Id":"a"},"Position":"End","Value":{"Id":"a","Enabled":true}}
```

## Wrap operation

`Wrap` replaces the value at `Path` with `Value`, after putting a copy of the existing value where `Value` holds the single `{"$Original": true}` object. It keeps what the asset and earlier definitions put at `Path`, so two mods can each add a parent around the same value. The optional `Expect` (`Any`, `String`, `Object`, `Array`) makes the operation inapplicable when the existing value is another kind. With the optional `Match` and `MatchPolicy`, `Path` names an array and the matching entries are wrapped, so the wrap does not depend on an entry's position. It is available in marker-free neutral definitions only.

```json
{"Op":"Wrap","Path":"/Action","Expect":"String","Value":{"Steps":[{"$Original":true},"Added"]}}
```

A missing path, a `null` value, or an unexpected kind follows `Required`. A missing or repeated marker is a structural error. A wrap records one `wrap` effect at `Path`, or at each wrapped entry's index with `Match`, instead of leaf writes.

## Cross-asset merge operations

`OverlayFromAsset` imports an entire exact `Source` asset into the current target. It recursively merges objects, with source leaves winning while unrelated target fields remain; later operations can override imported leaves. The source is read from the immutable generation snapshot, and `Source` does not accept `glob:` selectors. The native editor labels this operation **Overlay entire asset**.

`MergeObjectFromAsset` imports one object from an exact source asset into an existing target object. `SourcePath` is an optional JSON Pointer and defaults to the source root. `Path` must select an existing object, or it can be empty to select the document root. Source leaves win and unrelated destination fields remain. The native editor labels this operation **Merge object from asset**.

Missing sources or selected paths, non-object source values, and non-object destinations are applicability failures. Set `Required` to `false` to report and skip those failures without rejecting the target. Self-overlay is rejected, and both operations resolve only against the original source snapshot.

```json
{"Op":"OverlayFromAsset","Source":"Server/Test/Source.json"}
```

```json
{"Op":"MergeObjectFromAsset","Source":"Server/Test/Source.json","SourcePath":"/Shared","Path":"/Destination"}
```

## Conflict diagnostics and policy

Patchwork compares successful concrete effects from different definitions on the same `(target, path, effect kind)`. Effect kinds are `write`, `array-membership`, `array-order`, and `wrap`. Two definitions that wrap the same path produce one `wrap` row: both wraps are applied, with the later one outside. Writes from one definition are presumed intentional. Reports distinguish same-pack and cross-pack overlaps, and classify each row as `redundant-identical` or `material-overlap`; written values and fingerprints are never displayed. A third classification, `moved-target`, warns that a later operation's written `Path` runs through or changes a value an earlier definition wrapped, or runs through a numeric index of an array an earlier definition changed. Its path is the later operation's `Path` and its effect kind is the earlier change's kind. `moved-target` rows never trigger `ConflictPolicy: Reject`, and the summary line adds their count only when there is at least one.

`/patchwork status` includes bounded material and redundant counts. Use `/patchwork conflicts` for the latest value-redacted rows, or `/patchwork conflicts <exact-target>` to filter one target. The command shows at most 32 detail rows and then an overflow count.

Neutral definitions may set a root `ConflictPolicy`:

- `Report` (default) applies the definition and reports overlaps it introduces.
- `Allow` applies the definition and suppresses its introduced rows from the actionable report.
- `Reject` stops only the affected target when this definition introduces an overlap. Later definitions are not applied to that target, while unrelated targets continue; a normal reload retains that target's previously published generated bytes when available.

Policy belongs to the later definition in deterministic order. It is not ownership, locking, permission, or authorization.

## Generation triggers

Patchwork generates at startup, through an authorized `/patchwork reload`, and automatically after a relevant directory-pack asset or definition change. Automatic changes wait one second so a small edit burst becomes one reload; one further pass is queued when another relevant change arrives while that pass is running. Only the elected runtime owns this controller, and Patchwork's generated pack is ignored so its own output cannot retrigger it.

The dependency index determines which source-asset changes are relevant. Definition changes and pack registration/removal are always considered; target expansions, exact cross-asset sources, and glob prefixes narrow ordinary source-asset changes. Archive-pack edits and unregistered mod-data changes still use the manual command or a restart.

Every pass captures a fresh view of loaded asset packs, installed plugins, plugin versions, and registered mod-data roots. Condition documents are cached only for that pass.

## Generated pack

Pack ID:

```text
Alechilles:Patchwork_GeneratedPatches
```

Default root:

```text
<server-or-save-root>/mods/Alechilles_Patchwork/GeneratedPatches
```

The active root contains Hytale `manifest.json`, `patchwork-manifest.json`, and generated targets. The Patchwork manifest records each target path, byte length, and SHA-256 integrity hash; it does not contain source content or condition data.

Patchwork owns this directory. Do not edit generated files by hand or place patch definitions inside it.

## Startup publication

Startup generation is staged under a unique sibling directory and verified before activation. If a previous generated pack exists, Patchwork preserves it as last-known-good until the replacement is proven active.

Diagnostic names include unique staging, prior, and failed-new directories. A successful replacement normally retains the previous generated root under `Diagnostics/GeneratedPatches-prior-*` as last-known-good evidence, so a prior directory alone does not indicate failure. A failed-new directory or a prior directory referenced by an unresolved publication result is failure evidence. After each successful publication Patchwork keeps the five newest prior and five newest failed-new copies (plus the copy that publication just made) and deletes older ones. Copy anything you need to keep for diagnosis out of `Diagnostics` before the next restart.

A target can be rejected without blocking unrelated valid targets. Patchwork reports scan failures and rejected targets while publishing only a verified generated pack.

## Reload transactions

`/patchwork reload` admits only one administration operation at a time. It rescans current generated output, takes a fresh input snapshot, creates a new plan, writes the exact generated manifest, and applies target-local transactions.

For monitored Hytale server asset stores, Patchwork uses the generated provider's normal monitor event as reload evidence. A target is `hot-reloaded` only after that event names Patchwork's generated provider and the expected asset path, with the expected generated bytes still present. Patchwork never calls a generic asset reload merely because a file was written.

Common, custom, and unknown stores, disabled monitoring, and missing or mismatched evidence remain `restart-required` (or fail without claiming a live update). An embedding plugin can still contribute an explicit host adapter; targets accepted and confirmed by that adapter are reported as `adapter-reloaded`.

Target outcomes:

| Outcome | Meaning |
| --- | --- |
| `generated` | Target is present in the current generated inventory. |
| `removed` | Previously generated target was intentionally removed and confirmed. |
| `hot-reloaded` | A monitored Hytale server-store target was confirmed by the expected generated-provider/path event. |
| `adapter-reloaded` | A host contribution reloaded and confirmed the target. |
| `restart-required` | The desired generated state—replacement bytes or removal—is committed on disk, but it cannot be safely applied live. Restart the server to consume it. |
| `stale` | The live target could not be confirmed at the expected state. |
| `rollback-failed` | Apply failed and Patchwork could not prove the prior target was restored. Treat live state as uncertain. |
| `skipped` | Definition or condition was intentionally not applied. |
| `failed` | Scan, parse, condition, generation, apply, or confirmation failed for the target. |

Patchwork preserves durable rollback evidence when live state cannot be reconciled. Do not claim success from file presence alone; use status and the server log.

## Status

`/patchwork status` shows bounded, sanitized information:

- active/passive runtime candidates and election reasons;
- host contributions;
- neutral and legacy root eligibility;
- last generation epoch, inventory count, skips, and failures;
- last reload epoch, manifest state, integrity state, and per-target categories, including whether live confirmation was observed.

If current generated inventory cannot be safely scanned, status explicitly reports it as unknown. Condition source values, expected values, document contents, rollback bytes, and registration tokens are not exposed.

## Self-test

`/patchwork selftest` creates one UUID-named run below Patchwork's self-test root. It writes isolated source, generated, and mod-data fixtures, runs the real generation engine, and verifies expected JSON pointers for the core operations, including matching merge/upsert, both cross-asset merges, explicit `glob:` targets, and an `Allow` conflict-policy application. It also covers `Add`, `Merge`, `Replace`, `Remove`, `Wrap`, `Insert`, `ReplaceMatching`, `RemoveMatching`, `MoveMatching`, and a mod-data condition. Host macros and automatic/live reload are covered by their own runtime tests because their behavior depends on an embedding host or Hytale lifecycle events.

The command reports the pass/fail result of each completed fixture in-game, followed by the overall reload category and cleanup result. If generation fails before any fixture completes, it reports that explicitly.

The production generated pack is not modified. Patchwork 1.4.1 does not supply the self-test with a live reload handle, so a successful isolated generation truthfully reports `restart-required`; the command validates generation and conditions, not live Hytale reload. A cancelled or failed test reports truthful generation and cleanup state. Cleanup failure retains the exact run as evidence.

## Recovery checklist

1. Run `/patchwork status` and capture the active provider, epoch, roots, manifest state, integrity state, and affected target categories.
2. Inspect the server log for the first Patchwork failure associated with that epoch.
3. For `restart-required`, restart normally; do not force a generic reload.
4. For `stale`, verify the host adapter or Hytale event that should confirm the exact target and hash.
5. For `rollback-failed`, stop further reload attempts, preserve Patchwork diagnostic directories, and restart from known-good assets.
6. For `RECOVERY_REQUIRED`, let the owning plugin's retained lifecycle handle retry shutdown/unregister. Do not install or hot-swap another runtime until cleanup succeeds.
7. If a standalone copy unexpectedly wins, compare its runtime version with the embedded candidates shown by status. Election is version-first; standalone is only an equal-version tie-breaker.

## Filesystem boundary

Patchwork rejects observable path escape, symbolic-link, reparse-like, identity, and content changes around condition and generated-output reads. On platforms without descriptor-relative directory traversal, a precisely timed hostile same-process swap cannot be eliminated. This is an integrity boundary, not a sandbox: a malicious Java mod already has equivalent process filesystem access.
