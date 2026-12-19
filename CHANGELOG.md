# Changelog

## Unreleased

### Added

- `Wrap` accepts `Match` and `MatchPolicy`. Point `Path` at a list and Patchwork wraps the entries that match, so
  the wrap still finds its entry when another mod adds, removes, or moves entries in that list first.
- The conflict report warns with a new `moved-target` row when a patch's written `Path` runs through or changes a
  value an earlier patch wrapped, or picks a list entry by number after an earlier patch changed that list. Such a path can
  reach a different value than its author meant. These warnings do not make `ConflictPolicy: Reject` drop a
  target, and `/patchwork status` shows their count only when there are some.

### Changed

- The `Wrap` examples no longer pick a list entry by number, which can reach the wrong entry after another mod
  changes the list.
- Updated the embedded Beacon telemetry runtime to 2.1.2, which no longer reports an error when it tries to add
  the `/beacon` command while this mod is still starting or already shut down.

## 1.7.0 - Wrap and Smaller Jar - 2026-12-12

### Added

- New `Wrap` operation for patch files in `Server/Patchwork/Patches`. It puts the value already at a path inside a new
  value, at the spot marked with `{"$Original": true}`, so a patch can add a parent around an interaction without
  replacing what another mod put there. Two mods can wrap the same value; the later one goes on the outside. The
  optional `Expect` field skips the wrap when the value is not the expected kind (`String`, `Object` or `Array`).
  Older Patchwork versions reject a patch file that uses `Wrap`.
- `/patchwork conflicts` shows two wraps of the same path as one `wrap` row.

### Changed

- The Patchwork jar is about 295 KB smaller. It no longer bundles its own copy of Gson, because the Hytale
  server already ships one and always loaded that copy first.
- `patchwork-runtime` no longer passes Gson on to mods that embed it, so a host's jar shrinks by the same amount
  once it updates. A host that used Gson only through Patchwork keeps working: Gson comes from the Hytale server.
- Carries Beacon 2.1.1, whose embedded runtime is about 105 KB smaller. Telemetry behavior is unchanged.

### Fixed

- Automatic regeneration works again. Since 1.2.1, editing a patch definition or a patched asset in a directory
  pack on a running server did nothing until `/patchwork reload` or a restart, because the change watcher was
  never switched on after startup.
- When a host contribution cannot be removed and Patchwork's restore of the previous contributions also fails, the
  error now carries both reasons (for example `Timed out draining Patchwork administration work.`) instead of only
  `Contribution replay rollback failed`.

## 1.6.0 - Update 8 Support - 2026-12-07

### Changed

- One Patchwork jar now runs on Hytale 0.7.x and on Update 8 (0.8.x, including its pre-releases). Hytale 0.5
  and 0.6 are no longer supported.
- Patchwork now carries Beacon runtime 2.1.0, so its crash reports and stats also start on 0.8.

## 1.5.2 - Patches Survive a Windows File Lock - 2026-11-16

### Fixed

- A short Windows file lock while Patchwork swaps in its generated patches no longer leaves the world with no
  patches for that session. Patchwork now retries the swap for about a second and a half, and if it still fails,
  the log names the error.
- `Diagnostics` no longer grows forever. A successful startup keeps the five newest prior and failed-new copies
  and deletes older ones.

## 1.5.1 - Older Copies Stop Breaking Packs - 2026-10-29

### Fixed

- A patch file using syntax this copy of Patchwork does not know no longer fails its whole mod's asset pack.
  Every installed copy registers patch files with Hytale, including an older standalone that a newer embedded
  copy outvotes, so an outdated standalone Patchwork 1.4.x made Animal Husbandry 4.2.0 fail to load. Such files
  now load with a warning, and the newest copy still decides whether they apply.

## 1.5.0 - Host Settings - 2026-10-29

### Added

- Added the `Setting` condition. It checks a setting supplied by a host mod such as Tamework, for example
  `{ "Setting": { "Id": "AH_WildDragons", "Is": false } }`, with `Is`, `AtLeast`, and `AtMost` tests.
  If no host provides the setting, the condition does not match and the asset keeps its shipped value.
- Added `{ "$Setting": "<id>" }` values. Inside any operation `Value`, an object with only `$Setting` is
  replaced by that setting's current value. A missing setting fails the operation, following its `Required` setting.
- Added `PatchworkHostContribution.settingValues()` so an embedding host can supply settings. Patchwork reads
  them once at the start of every generation pass.
- Added `EmbeddedPatchworkService.requestRegeneration()` and `PatchworkRegenerationResult` so a host can ask
  for the same pass as `/patchwork reload` after a setting changes.
- Added `Setting` to the native Asset Editor condition choices and to the portable authoring schemas and
  capabilities.

### Fixed

- `/patchwork reload` no longer fails with "Invalid generated-pack dependency ID" on servers that have
  asset packs whose names are not `Group:Name` plugin IDs. Those packs are left out of the generated pack's
  dependencies, with one warning naming each.
- A reload that reports a diagnostic now writes it to the server log, as its message already said.
- Removing a generated override of an asset another pack also provides now reloads live. Hytale reloads the
  other pack's file instead of reporting a removal; Patchwork used to treat that as unconfirmed and roll back.
- Each reload target that does not reload live is now logged with its state and reason.

## 1.4.4 - Update Checker and Telemetry Hotfix - 2026-10-22

### Added

- Added the `preview` module, a headless `patchwork-preview` command-line jar for asset tooling.
  It runs the real generation pass over named pack roots and reports each overlay's outcome,
  the final documents and conflict values. See [docs/Preview.md](docs/Preview.md).

### Fixed

- Updated the embedded Beacon telemetry runtime to 2.0.5. When a telemetry upload hits a JVM error, such as
  running out of memory or native threads, it now counts as a failed upload and is retried later instead of
  crashing the upload thread and creating a flood of new crash reports.

### Changed

- Added the CurseForge project ID to the plugin manifest so update checkers can identify the project without a manual mapping.
- Configured the same project ID for Gradle manifest generation.

## 1.4.3 - Hytale 0.7 Compatibility Hotfix - 2026-10-13

### Changed

- Replaced the Patchwork Source Available License 1.0 with GNU GPL version 3
  only and an explicit attribution clause under section 7(b) at the top of
  `LICENSE.txt`, following Tamework's license format.
- Included the license and attribution notice in runtime and standalone JARs.
- Expanded declared Hytale server compatibility to include stable `0.7.0` and `0.7.0-pre.4`, while retaining Update 5 and Update 6 support.

## 1.4.2 - Beacon Consent Hotfix - 2026-09-05

### Fixed

- Updated embedded Beacon to 2.0.1 to fix consent row toggles and keep the
  Enabled checkbox synchronized with the selected telemetry types.

## 1.4.1 - Beacon Runtime Migration - 2026-09-01

### Changed

- Migrated Patchwork's embedded runtime dependency to
  `com.alechilles:beacon-runtime:2.0.0`.
- Moved the passive Patchwork descriptor to
  `META-INF/beacon/projects/patchwork.json`.
- Updated the standalone and embedded Patchwork release version to `1.4.1`.

### Compatibility

- Beacon 2.0.0 is a breaking rename. Update Java imports from
  `com.alechilles.alecstelemetry` to `com.alechilles.beacon` and update namespaced
  descriptor paths before upgrading.
- Patchwork's standalone/embedded election, passive project identity, consent
  categories, and failure behavior remain unchanged.

## 1.4.0 - Root Merge Support - 2026-08-31

### Changed

- Allowed `Merge` and neutral `MergeObjectFromAsset` operations to use the
  empty RFC 6901 pointer and deep-merge the document root. Other mutation
  operations still require a non-root path.

## 1.3.5 - Embedded Telemetry Metadata Hotfix - 2026-08-30

### Fixed

- Corrected the embedded Alec's Telemetry version metadata to `1.2.3` so
  Patchwork reports the actual bundled runtime version.

## 1.3.4 - Stable 0.6 Compatibility Hotfix - 2026-08-27

### Changed

- Updated the standalone build target to stable Hytale `0.6.0` and standardized
  its server compatibility range on `>=0.5.0 <0.7.0`.

### Fixed

- Reduced repeated Windows filesystem checks during safe generated-pack path
  validation. Patchwork self-tests and generation no longer spend minutes
  rescanning trusted server-root ancestors.

## 1.3.3 - Embedded Telemetry Discovery Fix - 2026-08-18

### Fixed

- Added the Patchwork runtime version and passive heartbeat capability to the packaged telemetry
  descriptor. Tamework and other shaded hosts no longer report that Patchwork's passive telemetry
  descriptor is incomplete when a player becomes ready.
- Generated the descriptor version from the Gradle or Maven project version so release updates do
  not require a separate hard-coded telemetry version.

## 1.3.2 - Standalone Packaging Hotfix - 2026-08-15

### Changed

- Updated the embedded Alec's Telemetry runtime from `1.1.0` to `1.2.1`.

### Fixed

- Started the standalone Patchwork provider during plugin setup so it registers before Hytale's
  startup asset-load event. Embedded lifecycle guidance now requires the same setup-phase start
  and contribution registration.
- Added the runtime implementation version to the Gradle standalone JAR. Patchwork can now start
  without an embedding mod and will not use another plugin's runtime version.
- Removed test-only filesystem, JSON Schema, and logging libraries from the Gradle standalone JAR.
- Published the embedded Telemetry Common UI assets from the standalone asset pack so
  `/telemetry consent` can open without the standalone Telemetry mod.

## 1.3.1 - Telemetry Consent Fix - 2026-08-14

### Fixed

- Limited Patchwork telemetry consent and collection to uncaught exception crash reports and
  anonymous aggregate stats. Removed the unused setup/start/removal crash sources, error,
  lifecycle, performance, usage, breadcrumb, and manual-report capabilities.
- Added a namespaced Patchwork icon for consent and project-selection UI in standalone and
  embedded installations.

## 1.3.0 - Hosted Telemetry Contributions - 2026-08-08

### Added

- Added an independent hosted Alec's Telemetry project for Patchwork. The runtime dependency
  is transitive for embedders, consent is project-scoped, and bounded generation/reload,
  lifecycle, error, performance, usage, stats, and report capabilities are descriptor-gated.
- Added namespaced descriptor loading so Patchwork's telemetry project does not collide with a
  host mod's conventional `Server/Telemetry/project.json`.

### Compatibility

- Patchwork telemetry uses `alecstelemetry-runtime:1.1.0`; telemetry failures are swallowed
  after bounded warnings and never block Patchwork lifecycle or reload operations.
- Contributed projects are hosted-only. Base-project ID collisions and live same-ID
  replacement/fallback promotion requires a server restart.

## 1.2.2 - 2026-08-06

### Fixed

- Restored Patchwork discovery for asset packs installed through symbolic links or Windows junctions, so linked development workspaces generate their patches normally.

## 1.2.1 - 2026-08-04

### Fixed

- Fixed Patchwork startup stalling while eagerly reading every asset body or resolving every asset's canonical path. Generation now indexes the active asset snapshot first, reads only definitions, targets, conditions, and cross-asset sources actually used by the pass, and does not start automatic regeneration from Hytale's initial pack-registration events.
- Fixed native Asset Editor controls for `When`, JSON condition `Source`, and `Match`/`Find`/`Existing` matchers. These object-only fields now open their guided choices instead of presenting a non-expandable typeless union.

## 1.2.0 - 2026-08-03

### Added

- Added the marker-free neutral Patchwork language for `Server/Patchwork/Patches`, with closed structural validation, neutral authoring schema/capabilities, and structural failures reported as installation/version errors rather than optional-operation skips; explicit format 1/2 files remain lossless.
- Added beginner-facing documentation for every native Patchwork definition and operation field, plus documented editor dropdowns for operation type, array position, and match policy.
- Added guided recursive native-editor schemas for `When` conditions, `$Equals`/`$Contains` matchers, arbitrary JSON `Value` fields, and object-only macro `Options`. This changes editor guidance only; portable patch JSON and runtime behavior are unchanged.
- Added neutral `MergeMatching` and `UpsertMatching` operations for deep-merging object entries selected by recursive matchers, with deterministic zero-match insertion for upserts.
- Added neutral `OverlayFromAsset` and `MergeObjectFromAsset` operations for exact-path, immutable-snapshot cross-asset object merges with source-wins semantics and optional applicability failures.
- Added sanitized mutation effects with canonical JSON SHA-256 fingerprints for tracing successful writes, array membership changes, and array order changes without retaining raw values.
- Added explicit `glob:` target selectors with `*`, `**`, and `?` tokens, deterministic immutable-snapshot expansion, generated-pack exclusion, deduplication, and zero-match warnings.
- Added generation dependency metadata for definition files, expanded targets, exact cross-asset sources, and glob stable prefixes; the index is descriptive and does not start a watcher.
- Added deterministic, value-redacted conflict reports for overlapping concrete effects, including same-pack/cross-pack scope and redundant-identical/material classifications; `/patchwork conflicts [target]` shows bounded detail rows.
- Added neutral `ConflictPolicy` choices `Report`, `Allow`, and `Reject`. Reject is target-local, stops later definitions for that target, retains prior generated bytes during normal reload when available, and never acts as ownership or authorization.
- Added elected, one-second-debounced automatic regeneration for relevant directory-pack definitions and asset changes, with one queued follow-up for changes that arrive during generation and generated-pack feedback exclusion.
- Added conservative built-in Hytale reload confirmation for monitored server asset stores: `hot-reloaded` now requires matching generated-provider, asset-path, and generated-byte evidence. Unsupported or unconfirmed routes remain restart-required.
- Expanded `/patchwork selftest` with isolated fixtures for neutral matching merge/upsert, both cross-asset operations, explicit glob targets, and an `Allow` conflict-policy application.
- Added the `install-plugin` Maven profile for installing the standalone jar directly into Hytale's user Mods directory.

### Fixed

- Fixed recursive Patchwork authoring schemas failing to mount in Hytale's Asset Editor because their shared definitions were placed in the editor-omitted `other.json` schema file.
- Fixed target resolution for registered asset packs installed through symbolic links or Windows junctions.
- Fixed recoverable scan failures and rejected targets incorrectly failing server startup after valid generated targets were published; warnings now identify each skipped file and reason.
- Fixed `/patchwork selftest` when standalone and embedded Patchwork copies are loaded by different Hytale plugin classloaders.
- Restored unversioned patch compatibility for root `$Comment` notes, object-based `Find`/`Existing` anchors, and path-based macro inputs.
- Refreshed the HyCreator handoff schema and test mod with marker-free examples for every neutral operation, including matching merge/upsert and cross-asset merge operations.
- Hardened generation snapshots against source-root identity and path races, and isolated condition-source resolution to the captured snapshot.

## 1.1.0 - 2026-08-02

### Added

- Added deterministic JSON asset patches with single- and multi-target definitions, five built-in operations, host macros, and per-target failure isolation.
- Added installed-mod, version, asset, target, and composable JSON conditions. JSON sources can read the target, another asset, or JSON under a registered Java mod data directory.
- Added the neutral `Server/Patchwork/Patches` root and compatibility discovery for `Server/Tamework/Patches` while Alec's Tamework is installed.
- Added reusable embedded runtime APIs for host macro providers, target reload adapters, and exact reload observations.
- Added standalone and embedded runtime election: the latest compatible version wins, with standalone preferred only for equal versions.
- Added startup publication with last-known-good quarantine, deterministic generated manifests, and recovery evidence.
- Added target-local reload transactions with host-adapter reload, restart-required, stale, rollback-failed, skipped, and failed outcomes. Standalone 1.1.0 conservatively requires restart because it does not provide a built-in live target route.
- Added `/patchwork status`, `/patchwork reload`, and `/patchwork selftest` for `patchwork.admin` administrators.
- Added an isolated self-test that exercises every built-in patch operation and mod-data-conditioned generation without changing production output, reports each completed fixture's in-game pass/fail result, and truthfully reports restart-required for its isolated result.
- Added Patchwork format 2 support with strict pointer and matcher semantics, `RequireFormat` compatibility guarding, matcher-based array operations, portable target-provider conditions, and a versioned authoring kit; format 1 remains an explicit legacy-compatible mode.
- Added standalone native Hytale asset registration for `Server/Patchwork/Patches`, including codec-generated definition and operation schemas, lossless portable JSON open/save, and validation through the portable Patchwork parser. The existing scanner remains the sole generation source, preventing duplicate application.

### Fixed

- Added the missing standalone mod icon at the artifact root beside `manifest.json`.
- Fixed target resolution for registered asset packs installed through symbolic links or Windows junctions.

### Removed

- Retired the Tamework-specific `TameworkSetting` condition. Use `JsonPathEquals` with a `ModData` source instead.
