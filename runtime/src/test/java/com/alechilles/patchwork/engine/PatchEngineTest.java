package com.alechilles.patchwork.engine;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import com.alechilles.patchwork.format.PatchDefinitionReader;
import com.alechilles.patchwork.format.PatchLanguage;
import com.alechilles.patchwork.format.JsonMatcher;
import com.alechilles.patchwork.format.JsonPointer;
import com.alechilles.patchwork.discovery.PatchSource;
import com.alechilles.patchwork.generation.GenerationAssetSnapshot;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Tests raw Patchwork JSON patch operation behavior. */
final class PatchEngineTest {

    private final PatchEngine engine = new PatchEngine();

    @TempDir
    Path temporary;

    @Test
    void addsToArrayWithJsonPointerAppendToken() {
        PatchEngine.PatchResult result = engine.apply(object("""
                { "items": ["first"] }
                """), List.of(definition("""
                { "Id": "append", "Target": "Server/Test.json", "Operations": [
                  { "Id": "append", "Op": "Add", "Path": "/items/-", "Value": "second" }
                ] }
                """)));

        assertEquals(List.of("first", "second"), result.patched().getAsJsonArray("items").asList().stream()
                .map(element -> element.getAsString()).toList());
    }

    @Test
    void appliesAddRemoveReplaceMergeAndInsertOperations() {
        PatchDefinition definition = definition("""
                { "Id": "operations", "Target": "Server/Test.json", "Operations": [
                  { "Id": "add", "Op": "Add", "Path": "/added", "Value": true },
                  { "Id": "merge", "Op": "Merge", "Path": "/nested", "Value": { "new": 2 } },
                  { "Id": "replace", "Op": "Replace", "Path": "/nested/old", "Value": 3 },
                  { "Id": "insert", "Op": "Insert", "Path": "/items", "Position": "After", "Find": { "id": "anchor" }, "Value": { "id": "inserted" } },
                  { "Id": "remove", "Op": "Remove", "Path": "/obsolete" }
                ] }
                """);

        PatchEngine.PatchResult result = engine.apply(object("""
                { "nested": { "old": 1 }, "items": [{ "id": "anchor" }], "obsolete": true }
                """), List.of(definition));

        assertTrue(result.patched().get("added").getAsBoolean());
        assertEquals(3, result.patched().getAsJsonObject("nested").get("old").getAsInt());
        assertEquals(2, result.patched().getAsJsonObject("nested").get("new").getAsInt());
        assertEquals("inserted", result.patched().getAsJsonArray("items").get(1).getAsJsonObject().get("id").getAsString());
        assertFalse(result.patched().has("obsolete"));
        assertEquals(5, result.applied().size());
    }

    @Test
    void skipsDisabledDefinitionsAndReportsInvalidJsonPointerPath() {
        PatchDefinition disabled = definition("""
                { "Id": "disabled", "Target": "Server/Test.json", "Enabled": false,
                  "Operations": [{ "Id": "add", "Op": "Add", "Path": "/added", "Value": true }] }
                """);
        PatchDefinition invalidPath = definition("""
                { "Id": "invalid", "Target": "Server/Test.json",
                  "Operations": [{ "Id": "add", "Op": "Add", "Path": "added", "Value": true }] }
                """);

        assertFalse(engine.apply(object("{}"), List.of(disabled)).patched().has("added"));
        PatchEngine.PatchFailureException exception = assertThrows(
                PatchEngine.PatchFailureException.class,
                () -> engine.apply(object("{}"), List.of(invalidPath))
        );
        assertEquals("invalid:add failed: Path must use JSON pointer syntax and start with '/': added", exception.getMessage());
    }

    @Test
    void permitsV2ObjectPropertyTokenWithLeadingZero() {
        PatchDefinition definition = definition("""
                { "FormatVersion": 2, "Id": "leading-zero", "Target": "Server/Test.json", "Operations": [
                  { "Op": "RequireFormat", "Version": 2 },
                  { "Op": "Add", "Path": "/01", "Value": 2 }
                ] }
                """);

        PatchEngine.PatchResult result = engine.apply(object("{ \"01\": 1 }"), List.of(definition));

        assertEquals(2, result.patched().get("01").getAsInt());
    }

    @Test
    void keepsLegacyOptionalMalformedPathAsExecutionTimeSkip() {
        PatchDefinition definition = definition("""
                { "Id": "legacy-optional", "Target": "Server/Test.json", "Operations": [
                  { "Id": "bad-path", "Op": "Add", "Path": "bad", "Value": 2, "Required": false }
                ] }
                """);

        PatchEngine.PatchResult result = engine.apply(object("{}"), List.of(definition));

        assertEquals(List.of("legacy-optional:bad-path failed: Path must use JSON pointer syntax and start with '/': bad"), result.skipped());
        assertFalse(result.patched().has("bad"));
    }

    @Test
    void rejectsLegacyMatcherOperationsAsUnsupported() {
        PatchDefinition definition = definition("""
                { "Id": "legacy-matcher", "Target": "Server/Test.json", "Operations": [
                  { "Id": "replace", "Op": "ReplaceMatching", "Path": "/items",
                    "Match": { "id": "b" }, "Value": { "id": "changed" } }
                ] }
                """);

        PatchEngine.PatchFailureException failure = assertThrows(PatchEngine.PatchFailureException.class,
                () -> engine.apply(object("{ \"items\": [{ \"id\": \"b\" }] }"), List.of(definition)));

        assertEquals("legacy-matcher:replace failed: Unsupported operation 'ReplaceMatching'.", failure.getMessage());
    }

    @Test
    void addsReplacesAndRemovesArrayEntriesByJsonPointerIndex() {
        PatchEngine.PatchResult result = engine.apply(object("""
                { "items": ["zero", "one", "two"] }
                """), List.of(definition("""
                { "Id": "array", "Target": "Server/Test.json", "Operations": [
                  { "Id": "add", "Op": "Add", "Path": "/items/1", "Value": "inserted" },
                  { "Id": "replace", "Op": "Replace", "Path": "/items/2", "Value": "replaced" },
                  { "Id": "remove", "Op": "Remove", "Path": "/items/3" }
                ] }
                """)));

        assertEquals(List.of("zero", "inserted", "replaced"), strings(result.patched(), "items"));
    }

    @Test
    void deepMergesNestedObjectsWithoutDiscardingExistingFields() {
        PatchEngine.PatchResult result = engine.apply(object("""
                { "config": { "nested": { "kept": true, "changed": 1 }, "top": "kept" } }
                """), List.of(definition("""
                { "Id": "merge", "Target": "Server/Test.json", "Operations": [
                  { "Id": "merge", "Op": "Merge", "Path": "/config", "Value": { "nested": { "changed": 2, "added": true } } }
                ] }
                """)));

        JsonObject nested = result.patched().getAsJsonObject("config").getAsJsonObject("nested");
        assertTrue(nested.get("kept").getAsBoolean());
        assertEquals(2, nested.get("changed").getAsInt());
        assertTrue(nested.get("added").getAsBoolean());
        assertEquals("kept", result.patched().getAsJsonObject("config").get("top").getAsString());
    }

    @Test
    void neutralRootMergeCreatesMissingObjectsAndPreservesExistingEntries() {
        PatchDefinition definition = neutralDefinition("""
                { "Id":"merge-root", "Op":"Merge", "Path":"", "Value": {
                  "RandomAttachmentSets": {
                    "AH_Saddle": { "None": { "Weight": 1 }, "Yes": { "Weight": 0 } }
                  }
                } }
                """);

        PatchEngine.PatchResult missing = engine.apply(object("{\"Model\":\"Cow\"}"), List.of(definition));
        PatchEngine.PatchResult existing = engine.apply(object("""
                { "Model":"Cow", "RandomAttachmentSets": {
                  "ThirdPartyHorns": { "Default": { "Weight": 1 } }
                } }
                """), List.of(definition));

        assertTrue(missing.patched().getAsJsonObject("RandomAttachmentSets").has("AH_Saddle"));
        JsonObject attachmentSets = existing.patched().getAsJsonObject("RandomAttachmentSets");
        assertTrue(attachmentSets.has("ThirdPartyHorns"));
        assertTrue(attachmentSets.has("AH_Saddle"));
    }

    @Test
    void explicitFormatTwoMergeCanTargetTheDocumentRoot() {
        PatchDefinition definition = v2Definition("""
                { "Id":"merge-root", "Op":"Merge", "Path":"", "Value": { "Enabled":true } }
                """);

        PatchEngine.PatchResult result = engine.apply(object("{\"Keep\":true}"), List.of(definition));

        assertTrue(result.patched().get("Keep").getAsBoolean());
        assertTrue(result.patched().get("Enabled").getAsBoolean());
    }

    @Test
    void overlayReadsOriginalSnapshotAndLaterOperationsWin() throws IOException {
        GenerationAssetSnapshot assets = snapshot(Map.of(
                "Server/Test/Source.json", "{\"Shared\":{\"A\":1},\"FromSource\":true}"));
        PatchDefinition definition = neutralDefinition("""
                { "Id":"overlay", "Op":"OverlayFromAsset", "Source":"Server/Test/Source.json" }
                """);
        PatchDefinition later = neutralDefinition("""
                { "Id":"replace", "Op":"Replace", "Path":"/Shared/A", "Value":9 }
                """);

        PatchEngine.PatchResult result = engine.apply(object("{\"Shared\":{\"B\":2}}"),
                List.of(definition, later),
                new PatchEngine.ApplicationContext("Server/Test/Target.json", assets));

        assertEquals(object("{\"A\":9,\"B\":2}"), result.patched().getAsJsonObject("Shared"));
        assertTrue(result.patched().get("FromSource").getAsBoolean());
    }

    @Test
    void mergeObjectSelectsSourcePathAndExistingDestination() throws IOException {
        GenerationAssetSnapshot assets = snapshot(Map.of(
                "Server/Test/Source.json", "{\"Shared\":{\"Imported\":2}}"));
        PatchDefinition definition = neutralDefinition("""
                { "Id":"merge-object", "Op":"MergeObjectFromAsset", "Source":"Server/Test/Source.json",
                  "SourcePath":"/Shared", "Path":"/Destination" }
                """);

        JsonObject merged = engine.apply(object("{\"Destination\":{\"Keep\":1}}"), List.of(definition),
                new PatchEngine.ApplicationContext("Server/Test/Target.json", assets)).patched();

        assertEquals(object("{\"Keep\":1,\"Imported\":2}"), merged.getAsJsonObject("Destination"));
    }

    @Test
    void mergeObjectFromAssetCanMergeIntoTheNeutralDocumentRoot() throws IOException {
        GenerationAssetSnapshot assets = snapshot(Map.of(
                "Server/Test/Source.json", "{\"Shared\":{\"Imported\":2}}"));
        PatchDefinition definition = neutralDefinition("""
                { "Id":"merge-object-root", "Op":"MergeObjectFromAsset", "Source":"Server/Test/Source.json",
                  "SourcePath":"/Shared", "Path":"" }
                """);

        JsonObject merged = engine.apply(object("{\"Keep\":1}"), List.of(definition),
                new PatchEngine.ApplicationContext("Server/Test/Target.json", assets)).patched();

        assertEquals(object("{\"Keep\":1,\"Imported\":2}"), merged);
    }

    @Test
    void missingCrossAssetSourceIsSkippedWhenOptional() throws IOException {
        PatchDefinition definition = neutralDefinition("""
                { "Id":"missing", "Op":"OverlayFromAsset", "Source":"Server/Test/Missing.json", "Required":false }
                """);

        PatchEngine.PatchResult result = engine.apply(object("{\"Keep\":true}"), List.of(definition),
                new PatchEngine.ApplicationContext("Server/Test/Target.json", snapshot(Map.of())));

        assertEquals(object("{\"Keep\":true}"), result.patched());
        assertEquals(List.of("neutral-replace:missing failed: Asset source is missing: Server/Test/Missing.json"), result.skipped());
    }

    @Test
    void selfOverlayIsRejected() throws IOException {
        GenerationAssetSnapshot assets = snapshot(Map.of(
                "Server/Test/Target.json", "{\"Keep\":true}"));
        PatchDefinition definition = neutralDefinition("""
                { "Id":"self", "Op":"OverlayFromAsset", "Source":"Server/Test/Target.json" }
                """);

        PatchEngine.PatchFailureException failure = assertThrows(PatchEngine.PatchFailureException.class,
                () -> engine.apply(object("{\"Keep\":true}"), List.of(definition),
                        new PatchEngine.ApplicationContext("Server/Test/Target.json", assets)));

        assertEquals("neutral-replace:self failed: OverlayFromAsset cannot overlay the current target asset.", failure.getMessage());
    }

    @Test
    void tracesEqualAndChangedMergeLeavesWithoutRetainingValues() {
        PatchDefinition definition = neutralDefinition("""
                { "Id":"trace", "Op":"Merge", "Path":"/Nested",
                  "Value":{"A":1,"Nested":{"B":3}} }
                """);

        PatchEngine.PatchResult result = engine.apply(object("""
                { "Nested": { "A": 1, "Nested": { "B": 2 } } }
                """), List.of(definition));

        assertEquals(List.of("/Nested/A", "/Nested/Nested/B"),
                result.effects().stream().map(MutationEffect::path).toList());
        assertEquals(MutationEffect.Kind.WRITE, result.effects().getFirst().kind());
        assertFalse(result.effects().getFirst().valueFingerprint().isBlank());
        assertEquals(0L, result.effects().getFirst().operationOrder());
        assertEquals(64, result.effects().getFirst().valueFingerprint().length(),
                "fingerprints are represented independently from raw JSON values");
    }

    @Test
    void mergeMatchingDeepMergesMatchingObjectsFromOneSnapshot() {
        PatchDefinition definition = neutralDefinition("""
                { "Id":"merge-matching", "Op":"MergeMatching", "Path":"/Rows",
                  "Match":{"Data":{"X":{"$Equals":1}}}, "MatchPolicy":"All",
                  "Value":{"Data":{"Y":3}} }
                """);

        JsonObject result = engine.apply(object("""
                { "Rows": [ { "Id":"a", "Data":{"X":1} }, { "Id":"b", "Data":{"X":2} } ] }
                """), List.of(definition)).patched();

        assertEquals(object("{\"X\":1,\"Y\":3}"),
                result.getAsJsonArray("Rows").get(0).getAsJsonObject().get("Data"));
        assertEquals(object("{\"X\":2}"),
                result.getAsJsonArray("Rows").get(1).getAsJsonObject().get("Data"));
    }

    @Test
    void upsertMatchingInsertsExactlyOneObjectWhenNoMatchExists() {
        PatchDefinition definition = neutralDefinition("""
                { "Id":"upsert", "Op":"UpsertMatching", "Path":"/Rows",
                  "Match":{"Id":"a"}, "MatchPolicy":"All",
                  "Value":{"Id":"a", "Enabled":true} }
                """);

        JsonObject result = engine.apply(object("{\"Rows\":[]}"), List.of(definition)).patched();

        assertEquals(1, result.getAsJsonArray("Rows").size());
        assertEquals("a", result.getAsJsonArray("Rows").get(0).getAsJsonObject().get("Id").getAsString());
        assertEquals(1, result.getAsJsonArray("Rows").get(0).getAsJsonObject().get("Enabled").getAsBoolean() ? 1 : 0);
    }

    @Test
    void rejectsNeutralUpsertWithInvalidMatchPolicyBeforeZeroMatchInsertion() {
        JsonObject invalid = object("""
                { "Id":"invalid-policy", "Target":"Server/Test/Rows.json", "Operations":[
                  { "Op":"UpsertMatching", "Path":"/Rows", "Match":{"Id":"missing"},
                    "MatchPolicy":"Bogus", "Value":{"Id":"missing"} }
                ] }
                """);

        IllegalArgumentException failure = assertThrows(IllegalArgumentException.class, () -> PatchDefinition.parseAll(
                invalid, "test-pack", "patches/invalid-policy.json", 0, PatchLanguage.NEUTRAL));
        assertEquals("Patch 'invalid-policy' operation 0 MatchPolicy must be ExactlyOne, First, Last, or All.",
                failure.getMessage());
    }

    @Test
    void wrapSkipsAnUnexpectedKindWhenOptionalAndRejectsAValueWithoutTheMarker() {
        // Catches a Wrap written for a string reference nesting an object into a string-only field,
        // and a Wrap without $Original silently replacing the value it was meant to keep.
        PatchDefinition guarded = neutralDefinition("""
                { "Id":"guarded", "Op":"Wrap", "Path":"/Use", "Expect":"String", "Required":false,
                  "Value":{"Run":{"$Original":true}} }
                """);
        JsonObject source = object("{\"Use\":{\"Interactions\":[\"A\"]}}");

        PatchEngine.PatchResult result = engine.apply(source, List.of(guarded));

        assertEquals(source, result.patched());
        assertEquals(1, result.skipped().size());
        assertTrue(result.effects().isEmpty());

        JsonObject markerless = object("""
                { "Id":"no-marker", "Target":"Server/Test.json", "Operations":[
                  { "Op":"Wrap", "Path":"/Use", "Required":false, "Value":{"Run":"Fixed"} }
                ] }
                """);
        IllegalArgumentException failure = assertThrows(IllegalArgumentException.class, () -> PatchDefinition.parseAll(
                markerless, "test-pack", "patches/no-marker.json", 0, PatchLanguage.NEUTRAL));
        assertEquals("Patch 'no-marker' operation 0 Wrap Value must contain exactly one {\"$Original\": true} marker.",
                failure.getMessage());
    }

    @Test
    void insertsAtStartEndAndBeforeAnAnchorAndSkipsExistingValues() {
        PatchEngine.PatchResult result = engine.apply(object("""
                { "items": [{ "id": "anchor" }, { "id": "present" }] }
                """), List.of(definition("""
                { "Id": "positions", "Target": "Server/Test.json", "Operations": [
                  { "Id": "start", "Op": "Insert", "Path": "/items", "Position": "Start", "Value": { "id": "start" } },
                  { "Id": "before", "Op": "Insert", "Path": "/items", "Position": "Before", "Find": { "id": "anchor" }, "Value": { "id": "before" } },
                  { "Id": "end", "Op": "Insert", "Path": "/items", "Position": "End", "Value": { "id": "end" } },
                  { "Id": "existing", "Op": "Insert", "Path": "/items", "Position": "End", "Existing": { "id": "present" }, "Value": { "id": "duplicate" } }
                ] }
                """)));

        assertEquals(List.of("start", "before", "anchor", "present", "end"), objectIds(result.patched(), "items"));
        assertEquals(3, result.applied().size());
        assertEquals(List.of("positions:existing (existing matcher already present)"), result.skipped());
    }

    @Test
    void failsRequiredMissingAnchorAndSkipsOptionalMissingAnchor() {
        PatchDefinition required = definition("""
                { "Id": "required", "Target": "Server/Test.json", "Operations": [
                  { "Id": "anchor", "Op": "Insert", "Path": "/items", "Position": "After", "Find": { "id": "missing" }, "Value": { "id": "new" } }
                ] }
                """);
        PatchDefinition optional = definition("""
                { "Id": "optional", "Target": "Server/Test.json", "Operations": [
                  { "Id": "anchor", "Op": "Insert", "Path": "/items", "Position": "After", "Required": false, "Find": { "id": "missing" }, "Value": { "id": "new" } }
                ] }
                """);

        PatchEngine.PatchFailureException failure = assertThrows(
                PatchEngine.PatchFailureException.class, () -> engine.apply(object("{ \"items\": [] }"), List.of(required))
        );
        assertEquals("required:anchor failed: Insert anchor not found for anchor.", failure.getMessage());
        PatchEngine.PatchResult optionalResult = engine.apply(object("{ \"items\": [] }"), List.of(optional));
        assertEquals(List.of("optional:anchor failed: Insert anchor not found for anchor."), optionalResult.skipped());
    }

    @Test
    void appliesStrictV2MatcherEqualityAndContainsShapes() {
        assertTrue(JsonMatcher.matches(JsonParser.parseString("1.0"), object("{ \"$Equals\": 1e0 }"), 2));
        assertTrue(JsonMatcher.matches(JsonParser.parseString("[\"a\", \"b\"]"),
                object("{ \"$Contains\": { \"$Equals\": \"b\" } }"), 2));
        assertThrows(IllegalArgumentException.class, () -> JsonMatcher.validateV2(object("{}")));
        assertThrows(IllegalArgumentException.class,
                () -> JsonMatcher.validateV2(object("{ \"$Equals\": 1, \"Id\": \"x\" }")));
    }

    @Test
    void rejectsStrictPointerIndexesAndDocumentMutationButKeepsLegacyIndexes() {
        assertThrows(IllegalArgumentException.class, () -> JsonPointer.tokens("", 2, true));
        assertThrows(IllegalArgumentException.class, () -> neutralDefinition("""
                { "Op":"Add", "Path":"", "Value":true }
                """));
        assertThrows(IllegalArgumentException.class, () -> neutralDefinition("""
                { "Op":"Macro", "Macro":"Example", "Path":"" }
                """));
        PatchDefinition strict = definition("""
                { "FormatVersion": 2, "Id": "strict-index", "Target": "Server/Test.json", "Operations": [
                  { "Op": "RequireFormat", "Version": 2 },
                  { "Op": "Replace", "Path": "/items/01", "Value": "changed" }
                ] }
                """);
        assertThrows(PatchEngine.PatchFailureException.class,
                () -> engine.apply(object("{ \"items\": [\"zero\", \"one\"] }"), List.of(strict)));

        PatchDefinition legacy = definition("""
                { "Id": "legacy-index", "Target": "Server/Test.json", "Operations": [
                  { "Op": "Replace", "Path": "/items/01", "Value": "changed" }
                ] }
                """);
        PatchEngine.PatchResult result = engine.apply(object("{ \"items\": [\"zero\", \"one\"] }"), List.of(legacy));
        assertEquals("changed", result.patched().getAsJsonArray("items").get(1).getAsString());

        PatchDefinition legacyRootMerge = definition("""
                { "Id":"legacy-root", "Target":"Server/Test.json", "Operations": [
                  { "Op":"Merge", "Path":"", "Value": { "Enabled":true } }
                ] }
                """);
        assertThrows(PatchEngine.PatchFailureException.class,
                () -> engine.apply(object("{}"), List.of(legacyRootMerge)));
    }

    @Test
    void rejectsOptionalStructuralArrayTokenInsteadOfReturningPatchedResult() {
        PatchDefinition definition = definition("""
                { "FormatVersion": 2, "Id": "structural", "Target": "Server/Test.json", "Operations": [
                  { "Op": "RequireFormat", "Version": 2 },
                  { "Id": "before", "Op": "Add", "Path": "/before", "Value": true },
                  { "Id": "malformed", "Op": "Replace", "Path": "/items/01", "Value": "changed", "Required": false },
                  { "Id": "after", "Op": "Add", "Path": "/after", "Value": true }
                ] }
                """);

        assertThrows(PatchEngine.PatchFailureException.class,
                () -> engine.apply(object("{\"items\":[\"zero\",\"one\"]}"), List.of(definition)));
    }

    @Test
    void rejectsMalformedV2InsertMatchersDuringParsingEvenWhenOptional() {
        assertThrows(IllegalArgumentException.class, () -> PatchDefinition.parse(object("""
                { "FormatVersion": 2, "Id": "bad-find", "Target": "Server/Test.json", "Operations": [
                  { "Op": "RequireFormat", "Version": 2 },
                  { "Op": "Insert", "Path": "/items", "Position": "Before", "Find": {},
                    "Value": { "id": "new" }, "Required": false }
                ] }
                """), "test-pack", "patches/bad-find.json"));
        assertThrows(IllegalArgumentException.class, () -> PatchDefinition.parse(object("""
                { "FormatVersion": 2, "Id": "bad-existing", "Target": "Server/Test.json", "Operations": [
                  { "Op": "RequireFormat", "Version": 2 },
                  { "Op": "Insert", "Path": "/items", "Existing": {},
                    "Value": { "id": "new" }, "Required": false }
                ] }
                """), "test-pack", "patches/bad-existing.json"));
    }

    @Test
    void replacesEveryMatchingArrayEntryUsingOneSnapshot() {
        PatchEngine.PatchResult result = engine.apply(object("""
                { "items": [{"id":"a"},{"id":"b"},{"id":"b"},{"id":"c"}] }
                """), List.of(v2Definition("""
                { "Id":"replace", "Op":"ReplaceMatching", "Path":"/items", "Match":{"id":"b"},
                  "MatchPolicy":"All", "Value":{"id":"replaced"} }
                """)));

        assertEquals(List.of("a", "replaced", "replaced", "c"), objectIds(result.patched(), "items"));
        assertEquals(List.of("v2:v2#0", "v2:replace"), result.applied());
    }

    @Test
    void appliesNeutralMatcherOperationsWithStrictSemantics() {
        PatchDefinition neutral = neutralDefinition("""
                { "Id":"neutral-replace", "Op":"ReplaceMatching", "Path":"/items",
                  "Match":{"id":"old"}, "Value":{"id":"new"} }
                """);

        assertEquals(PatchLanguage.NEUTRAL, neutral.language());
        assertEquals(0, neutral.formatVersion());
        assertEquals(0, neutral.operations().getFirst().formatVersion());

        PatchEngine.PatchResult result = engine.apply(object("""
                {"items":[{"id":"old"},{"id":"keep"}]}
                """), List.of(neutral));

        assertEquals(List.of("new", "keep"), objectIds(result.patched(), "items"));
        assertEquals(List.of("neutral-replace:neutral-replace"), result.applied());
        assertEquals(List.of(), result.skipped());
    }

    @Test
    void replaceMatchingSupportsFirstLastAndAllPolicies() {
        PatchDefinition first = v2Definition("""
                { "Id":"first", "Op":"ReplaceMatching", "Path":"/items", "Match":{"id":"b"},
                  "MatchPolicy":"First", "Value":{"id":"first"} }
                """);
        PatchDefinition last = v2Definition("""
                { "Id":"last", "Op":"ReplaceMatching", "Path":"/items", "Match":{"id":"b"},
                  "MatchPolicy":"Last", "Value":{"id":"last"} }
                """);
        PatchDefinition all = v2Definition("""
                { "Id":"all", "Op":"ReplaceMatching", "Path":"/items", "Match":{"id":"b"},
                  "MatchPolicy":"All", "Value":{"id":"all"} }
                """);

        assertEquals(List.of("a", "first", "b", "c"), objectIds(
                engine.apply(object("{\"items\":[{\"id\":\"a\"},{\"id\":\"b\"},{\"id\":\"b\"},{\"id\":\"c\"}] }"), List.of(first))
                        .patched(), "items"));
        assertEquals(List.of("a", "b", "last", "c"), objectIds(
                engine.apply(object("{\"items\":[{\"id\":\"a\"},{\"id\":\"b\"},{\"id\":\"b\"},{\"id\":\"c\"}] }"), List.of(last))
                        .patched(), "items"));
        assertEquals(List.of("a", "all", "all", "c"), objectIds(
                engine.apply(object("{\"items\":[{\"id\":\"a\"},{\"id\":\"b\"},{\"id\":\"b\"},{\"id\":\"c\"}] }"), List.of(all))
                        .patched(), "items"));
    }

    @Test
    void replaceMatchingRejectsZeroAndAmbiguousExactlyOneMatches() {
        PatchDefinition zero = v2Definition("""
                { "Id":"zero", "Op":"ReplaceMatching", "Path":"/items", "Match":{"id":"missing"},
                  "Value":{"id":"replacement"} }
                """);
        PatchDefinition ambiguous = v2Definition("""
                { "Id":"ambiguous", "Op":"ReplaceMatching", "Path":"/items", "Match":{"id":"b"},
                  "Value":{"id":"replacement"} }
                """);

        PatchEngine.PatchFailureException zeroFailure = assertThrows(PatchEngine.PatchFailureException.class,
                () -> engine.apply(object("{\"items\":[{\"id\":\"a\"}]}"), List.of(zero)));
        assertEquals("v2:zero failed: ReplaceMatching found no matching entries for zero.", zeroFailure.getMessage());
        PatchEngine.PatchFailureException ambiguousFailure = assertThrows(PatchEngine.PatchFailureException.class,
                () -> engine.apply(object("{\"items\":[{\"id\":\"b\"},{\"id\":\"b\"}]}"), List.of(ambiguous)));
        assertEquals("v2:ambiguous failed: ReplaceMatching found multiple matching entries for ambiguous.", ambiguousFailure.getMessage());
    }

    @Test
    void matchingOperationsRequireAnArrayAndOptionalFailuresAreSkipped() {
        PatchDefinition optional = v2Definition("""
                { "Id":"not-array", "Op":"RemoveMatching", "Path":"/items", "Required":false,
                  "Match":{"id":"b"} }
                """);

        PatchEngine.PatchResult result = engine.apply(object("{\"items\":{\"id\":\"b\"}}"), List.of(optional));

        assertEquals(List.of("v2:not-array failed: RemoveMatching target must be an array at /items."), result.skipped());
        assertEquals("b", result.patched().getAsJsonObject("items").get("id").getAsString());
    }

    @Test
    void removesAllMatchingEntriesFromHighestIndexToLowest() {
        PatchEngine.PatchResult result = engine.apply(object("""
                { "items": [{"id":"a"},{"id":"b"},{"id":"c"},{"id":"b"},{"id":"d"},{"id":"b"}] }
                """), List.of(v2Definition("""
                { "Id":"remove", "Op":"RemoveMatching", "Path":"/items", "Match":{"id":"b"},
                  "MatchPolicy":"All" }
                """)));

        assertEquals(List.of("a", "c", "d"), objectIds(result.patched(), "items"));
    }

    @Test
    void movesMatchingEntryBeforeAndAfterAnchorsOnEitherSide() {
        PatchDefinition before = v2Definition("""
                { "Id":"before", "Op":"MoveMatching", "Path":"/items", "Match":{"id":"a"},
                  "Position":"Before", "Find":{"id":"c"} }
                """);
        PatchDefinition after = v2Definition("""
                { "Id":"after", "Op":"MoveMatching", "Path":"/items", "Match":{"id":"c"},
                  "Position":"After", "Find":{"id":"a"} }
                """);

        assertEquals(List.of("b", "a", "c", "d"), objectIds(
                engine.apply(object("{\"items\":[{\"id\":\"a\"},{\"id\":\"b\"},{\"id\":\"c\"},{\"id\":\"d\"}]}"), List.of(before))
                        .patched(), "items"));
        assertEquals(List.of("a", "c", "b", "d"), objectIds(
                engine.apply(object("{\"items\":[{\"id\":\"a\"},{\"id\":\"b\"},{\"id\":\"c\"},{\"id\":\"d\"}]}"), List.of(after))
                        .patched(), "items"));
    }

    @Test
    void movesMatchingToStartAndEnd() {
        PatchDefinition start = v2Definition("""
                { "Id":"start", "Op":"MoveMatching", "Path":"/items", "Match":{"id":"c"},
                  "Position":"Start" }
                """);
        PatchDefinition end = v2Definition("""
                { "Id":"end", "Op":"MoveMatching", "Path":"/items", "Match":{"id":"a"},
                  "Position":"End" }
                """);

        assertEquals(List.of("c", "a", "b", "d"), objectIds(
                engine.apply(object("{\"items\":[{\"id\":\"a\"},{\"id\":\"b\"},{\"id\":\"c\"},{\"id\":\"d\"}]}"), List.of(start))
                        .patched(), "items"));
        assertEquals(List.of("b", "c", "d", "a"), objectIds(
                engine.apply(object("{\"items\":[{\"id\":\"a\"},{\"id\":\"b\"},{\"id\":\"c\"},{\"id\":\"d\"}]}"), List.of(end))
                        .patched(), "items"));
    }

    @Test
    void moveMatchingRejectsSelfAnchorAndSkipsAlreadyRequestedPosition() {
        PatchDefinition self = v2Definition("""
                { "Id":"self", "Op":"MoveMatching", "Path":"/items", "Match":{"id":"b"},
                  "Position":"After", "Find":{"id":"b"}, "Required":false }
                """);
        PatchDefinition noOp = v2Definition("""
                { "Id":"noop", "Op":"MoveMatching", "Path":"/items", "Match":{"id":"b"},
                  "Position":"Before", "Find":{"id":"c"} }
                """);

        PatchEngine.PatchResult selfResult = engine.apply(object("{\"items\":[{\"id\":\"a\"},{\"id\":\"b\"},{\"id\":\"c\"}]}"), List.of(self));
        assertEquals(List.of("v2:self failed: MoveMatching cannot use the moving entry as its own anchor."), selfResult.skipped());
        PatchEngine.PatchResult noOpResult = engine.apply(object("{\"items\":[{\"id\":\"a\"},{\"id\":\"b\"},{\"id\":\"c\"}]}"), List.of(noOp));
        assertEquals(List.of("v2:noop (already in requested position)"), noOpResult.skipped());
        assertEquals(List.of("v2:v2#0"), noOpResult.applied());
    }

    @Test
    void appliesEveryShippedFormatTwoValidAuthoringFixtureToItsPortableSource() throws Exception {
        for (String name : fixtureNames("authoring-kit/v2/valid")) {
            JsonObject parsed = PatchDefinitionReader.parse(fixtureBytes("authoring-kit/v2/valid/" + name),
                    "Fixture:Authoring", name, 0);
            PatchDefinition definition = PatchDefinition.parse(parsed, "Fixture:Authoring", name, 0);

            PatchEngine.PatchResult result = engine.apply(sourceFor(name), List.of(definition));

            assertEquals(expectedFor(name), result.patched(), name);
            assertTrue(result.applied().contains(definition.id() + ":" + definition.id() + "#0"), name);
        }
    }

    @Test
    void ambiguousExactlyOneFixtureFailsDuringEngineApplication() throws Exception {
        String name = "ambiguous-match.json";
        PatchDefinition definition = PatchDefinition.parse(
                PatchDefinitionReader.parse(fixtureBytes("authoring-kit/v2/invalid/" + name),
                        "Fixture:Authoring", name, 0),
                "Fixture:Authoring", name, 0);

        PatchEngine.PatchFailureException failure = assertThrows(PatchEngine.PatchFailureException.class,
                () -> engine.apply(object("{\"items\":[{\"id\":\"duplicate\"},{\"id\":\"duplicate\"}]}"),
                        List.of(definition)));

        assertEquals("ambiguous-match:replace failed: ReplaceMatching found multiple matching entries for replace.",
                failure.getMessage());
    }

    private static JsonObject sourceFor(String name) {
        return switch (name) {
            case "replace-matching.json" -> object("{\"items\":[{\"id\":\"a\"},{\"id\":\"b\"},{\"id\":\"b\"}]}" );
            case "move-matching.json" -> object("{\"items\":[{\"id\":\"a\"},{\"id\":\"b\"},{\"id\":\"c\"},{\"id\":\"d\"}]}" );
            case "remove-matching.json" -> object("{\"items\":[{\"id\":\"keep\"},{\"id\":\"remove\"},{\"id\":\"remove\"},{\"id\":\"tail\"}]}" );
            case "strict-equals.json" -> object("{\"items\":[{\"id\":\"a\",\"rank\":1},{\"id\":\"b\",\"rank\":1},{\"id\":\"b\",\"rank\":2}]}" );
            case "strict-contains.json" -> object("{\"items\":[{\"id\":\"one\",\"tags\":[\"x\",\"needle\"]},{\"id\":\"two\",\"tags\":[\"x\"]}]}" );
            case "target-provided-by.json" -> object("{\"items\":[{\"id\":\"gone\"},{\"id\":\"stay\"}]}" );
            default -> throw new IllegalArgumentException("No source fixture mapping for " + name);
        };
    }

    private static JsonObject expectedFor(String name) {
        return switch (name) {
            case "replace-matching.json" -> object("{\"items\":[{\"id\":\"a\"},{\"id\":\"changed\"},{\"id\":\"changed\"}]}" );
            case "move-matching.json" -> object("{\"items\":[{\"id\":\"a\"},{\"id\":\"c\"},{\"id\":\"b\"},{\"id\":\"d\"}]}" );
            case "remove-matching.json" -> object("{\"items\":[{\"id\":\"keep\"},{\"id\":\"tail\"}]}" );
            case "strict-equals.json" -> object("{\"items\":[{\"id\":\"a\",\"rank\":1},{\"id\":\"exact\"},{\"id\":\"b\",\"rank\":2}]}" );
            case "strict-contains.json" -> object("{\"items\":[{\"id\":\"two\",\"tags\":[\"x\"]}]}" );
            case "target-provided-by.json" -> object("{\"items\":[{\"id\":\"stay\"}]}" );
            default -> throw new IllegalArgumentException("No expected fixture mapping for " + name);
        };
    }

    private static List<String> fixtureNames(String directory) throws IOException, URISyntaxException {
        var resource = PatchEngineTest.class.getClassLoader().getResource(directory);
        if (resource == null) {
            throw new AssertionError("Missing fixture directory: " + directory);
        }
        try (Stream<Path> paths = Files.list(Path.of(resource.toURI()))) {
            return paths.filter(path -> path.getFileName().toString().endsWith(".json"))
                    .map(path -> path.getFileName().toString())
                    .sorted()
                    .toList();
        }
    }

    private static byte[] fixtureBytes(String resource) throws IOException {
        try (InputStream stream = PatchEngineTest.class.getClassLoader().getResourceAsStream(resource)) {
            if (stream == null) {
                throw new AssertionError("Missing fixture: " + resource);
            }
            return stream.readAllBytes();
        }
    }

    private static PatchDefinition definition(String json) {
        return PatchDefinition.parse(object(json), "test-pack", "patches/test.json");
    }

    private static PatchDefinition v2Definition(String operation) {
        return definition("""
                { "FormatVersion": 2, "Id": "v2", "Target": "Server/Test.json", "Operations": [
                  { "Op": "RequireFormat", "Version": 2 }, %s
                ] }
                """.formatted(operation));
    }

    private static PatchDefinition neutralDefinition(String operation) {
        return PatchDefinition.parseAll(object("""
                { "Id":"neutral-replace", "Target":"Server/Test.json", "Operations":[%s] }
                """.formatted(operation)), "test-pack", "patches/neutral.json", 0, PatchLanguage.NEUTRAL)
                .getFirst();
    }

    private GenerationAssetSnapshot snapshot(Map<String, String> assets) throws IOException {
        Path root = temporary.resolve("pack");
        for (Map.Entry<String, String> entry : assets.entrySet()) {
            Path path = root.resolve(entry.getKey());
            Files.createDirectories(path.getParent());
            Files.writeString(path, entry.getValue());
        }
        return GenerationAssetSnapshot.capture(List.of(PatchSource.directory("test-pack", 0, root)));
    }

    private static JsonObject object(String json) {
        return JsonParser.parseString(json).getAsJsonObject();
    }

    private static List<String> strings(JsonObject object, String arrayName) {
        return object.getAsJsonArray(arrayName).asList().stream().map(element -> element.getAsString()).toList();
    }

    private static List<String> objectIds(JsonObject object, String arrayName) {
        return object.getAsJsonArray(arrayName).asList().stream()
                .map(element -> element.getAsJsonObject().get("id").getAsString()).toList();
    }
}
