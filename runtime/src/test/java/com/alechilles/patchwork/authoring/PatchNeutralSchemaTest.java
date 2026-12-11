package com.alechilles.patchwork.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alechilles.patchwork.conflict.ConflictPolicy;
import com.alechilles.patchwork.engine.PatchDefinition;
import com.alechilles.patchwork.format.PatchLanguage;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.gson.JsonParser;
import com.networknt.schema.JsonSchema;
import com.networknt.schema.JsonSchemaFactory;
import com.networknt.schema.SpecVersion;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.stream.StreamSupport;
import org.junit.jupiter.api.Test;

/** Executable checks for the marker-free neutral authoring kit. */
final class PatchNeutralSchemaTest {
    private static final ObjectMapper JSON = new ObjectMapper();
    private final JsonSchema schema = loadSchema();

    @Test
    void acceptsMarkerFreeNeutralFixtureAndRejectsFormatMarkers() throws IOException {
        assertValid(readResource("authoring-kit/neutral/valid/marker-free.json"), "marker-free");
        assertValid(readResource("authoring-kit/neutral/valid/merge-matching.json"), "merge-matching");
        assertValid(readResource("authoring-kit/neutral/valid/upsert-matching.json"), "upsert-matching");
        assertValid(readResource("authoring-kit/neutral/valid/overlay-from-asset.json"), "overlay-from-asset");
        assertValid(readResource("authoring-kit/neutral/valid/merge-object-from-asset.json"), "merge-object-from-asset");
        assertValid(readResource("authoring-kit/neutral/valid/wrap.json"), "wrap");
        assertValid(JSON.readTree("""
                {"Id":"macro-path-input","Target":"Server/Test/A.json","Operations":[
                  {"Op":"Macro","Macro":"Example","Path":"/Items","Position":"After","Find":{"Id":"a"}}
                ]}
                """), "macro-path-input");
        assertValid(readResource("authoring-kit/neutral/valid/glob-targets.json"), "glob-targets");
        assertValid(readResource("authoring-kit/neutral/valid/conflict-policy.json"), "conflict-policy");
        assertInvalid(readResource("authoring-kit/neutral/invalid/upsert-relative-without-find.json"),
                "upsert-relative-without-find");
        assertInvalid(readResource("authoring-kit/neutral/invalid/source-glob.json"), "source-glob");
        assertInvalid(readResource("authoring-kit/neutral/invalid/wrap-without-original.json"), "wrap-without-original");
        assertInvalid(readResource("authoring-kit/neutral/invalid/raw-wildcard-target.json"), "raw-wildcard-target");
        assertInvalid(JSON.readTree("""
                {"FormatVersion":2,"Target":"Server/Test/A.json","Operations":[]}
                """), "format-marker");
    }

    @Test
    void schemaAndRuntimeAcceptCaseInsensitiveConflictPolicy() throws IOException {
        String text = """
                {"Id":"case-insensitive","Target":"Server/Test/Conflict.json",
                 "ConflictPolicy":"aLLoW","Operations":[]}
                """;
        JsonNode document = JSON.readTree(text);
        assertValid(document, "case-insensitive-conflict-policy");
        PatchDefinition definition = PatchDefinition.parseAll(
                JsonParser.parseString(text).getAsJsonObject(), "pack", "case-insensitive.json", 0, PatchLanguage.NEUTRAL)
                .getFirst();
        assertEquals(ConflictPolicy.ALLOW, definition.conflictPolicy());
    }

    @Test
    void acceptsDocumentRootObjectMerges() throws IOException {
        assertValid(JSON.readTree("""
                {"Id":"root-merge","Target":"Server/Test/A.json","Operations":[
                  {"Op":"Merge","Path":"","Value":{"Enabled":true}},
                  {"Op":"MergeObjectFromAsset","Source":"Server/Test/Source.json","Path":""}
                ]}
                """), "root-object-merges");
    }

    @Test
    void schemaAndRuntimeRejectTrailingNewlineConflictPolicy() throws IOException {
        String text = "{\"Id\":\"trailing-newline\",\"Target\":\"Server/Test/Conflict.json\","
                + "\"ConflictPolicy\":\"Allow\\n\",\"Operations\":[]}";
        JsonNode document = JSON.readTree(text);
        assertInvalid(document, "trailing-newline-conflict-policy");
        assertThrows(IllegalArgumentException.class, () -> PatchDefinition.parseAll(
                JsonParser.parseString(text).getAsJsonObject(), "pack", "trailing-newline.json", 0, PatchLanguage.NEUTRAL));
    }

    @Test
    void rejectsUnknownRootFieldsAndOperationNames() {
        assertInvalid(readResource("authoring-kit/neutral/invalid/unknown-root-field.json"), "unknown-root");
        assertInvalid(readResource("authoring-kit/neutral/invalid/unknown-operation.json"), "unknown-operation");
        assertInvalid(readResource("authoring-kit/neutral/invalid/upsert-invalid-match-policy.json"),
                "upsert-invalid-match-policy");
        assertInvalid(readResource("authoring-kit/neutral/invalid/unknown-conflict-policy.json"),
                "unknown-conflict-policy");
    }

    @Test
    void capabilitiesDeclareNeutralProfileWithoutCompatibilityOperation() throws IOException {
        Path path = Path.of("docs/authoring-kit/neutral/capabilities.json");
        if (!Files.exists(path)) path = Path.of("..", "docs/authoring-kit/neutral/capabilities.json");
        JsonNode capabilities = JSON.readTree(Files.readString(path));
        assertEquals("neutral", capabilities.get("profile").asText());
        assertEquals(false, capabilities.get("versionFieldRequired").asBoolean());
        assertEquals(true, capabilities.get("conflictPolicyCaseInsensitive").asBoolean());
        Set<String> operations = StreamSupport.stream(capabilities.get("operations").spliterator(), false)
                .map(JsonNode::asText)
                .collect(java.util.stream.Collectors.toUnmodifiableSet());
        assertEquals(Set.of("Add", "Merge", "Replace", "Remove", "Wrap", "Insert",
                "ReplaceMatching", "RemoveMatching", "MoveMatching", "MergeMatching", "UpsertMatching",
                "OverlayFromAsset", "MergeObjectFromAsset", "Macro"), operations);
    }

    private static JsonSchema loadSchema() {
        try {
            Path root = Path.of("docs/authoring-kit/neutral/patch-definition.schema.json");
            if (!Files.exists(root)) root = Path.of("..", "docs/authoring-kit/neutral/patch-definition.schema.json");
            return JsonSchemaFactory.getInstance(SpecVersion.VersionFlag.V202012)
                    .getSchema(JSON.readTree(Files.readString(root)));
        } catch (IOException failure) {
            throw new ExceptionInInitializerError(failure);
        }
    }

    private static JsonNode readResource(String resource) {
        try (var stream = PatchNeutralSchemaTest.class.getClassLoader().getResourceAsStream(resource)) {
            if (stream == null) throw new IllegalArgumentException("Missing resource: " + resource);
            return JSON.readTree(stream);
        } catch (IOException failure) {
            throw new IllegalArgumentException("Invalid resource: " + resource, failure);
        }
    }

    private void assertValid(JsonNode document, String name) {
        assertEquals(Set.of(), schema.validate(document), name);
    }

    private void assertInvalid(JsonNode document, String name) {
        assertTrue(!schema.validate(document).isEmpty(), name);
    }
}
