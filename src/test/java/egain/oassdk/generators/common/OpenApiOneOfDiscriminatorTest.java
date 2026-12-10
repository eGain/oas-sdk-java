package egain.oassdk.generators.common;

import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OpenApiOneOfDiscriminatorTest {

    private static Map<String, Object> spec(Map<String, Object> schemas) {
        return Map.of("components", Map.of("schemas", schemas));
    }

    private static Map<String, Object> branch(String kindEnum, List<String> required, boolean closed, String extraProp) {
        Map<String, Object> props = new LinkedHashMap<>();
        props.put("kind", kindEnum == null ? Map.of("type", "string") : Map.of("type", "string", "enum", List.of(kindEnum)));
        props.put("id", Map.of("type", "string"));
        props.put(extraProp, Map.of("type", "string"));
        Map<String, Object> schema = new LinkedHashMap<>();
        schema.put("type", "object");
        schema.put("required", required);
        schema.put("properties", props);
        if (closed) {
            schema.put("additionalProperties", false);
        }
        return schema;
    }

    private static Map<String, Object> ref(String name) {
        return Map.of("$ref", "#/components/schemas/" + name);
    }

    @Test
    void usesMappingValuesAndComputesCommonRequired() {
        Map<String, Object> schemas = new LinkedHashMap<>();
        schemas.put("Cat", branch("cat", List.of("kind", "id", "meow"), true, "meow"));
        schemas.put("Dog", branch("dog", List.of("kind", "id"), false, "bark"));
        Map<String, Object> pet = Map.of(
                "oneOf", List.of(ref("Cat"), ref("Dog")),
                "discriminator", Map.of("propertyName", "kind",
                        "mapping", Map.of("CAT", "#/components/schemas/Cat", "DOG", "#/components/schemas/Dog")));

        OpenApiOneOfDiscriminator.Info info = OpenApiOneOfDiscriminator.find(pet, spec(schemas));

        assertNotNull(info);
        assertEquals("kind", info.propertyName());
        assertEquals(List.of("CAT"), info.variants().get(0).values());
        assertEquals(List.of("DOG"), info.variants().get(1).values());
        assertEquals("Cat", info.variants().get(0).schemaName());
        assertTrue(info.variants().get(0).closed());
        assertFalse(info.variants().get(1).closed());
        assertEquals(Set.of("kind", "id"), info.requiredInEveryVariant());
        assertEquals(List.of("CAT", "DOG"), info.allValues());
    }

    @Test
    void withoutMappingFallsBackToEnumThenSchemaName() {
        Map<String, Object> schemas = new LinkedHashMap<>();
        schemas.put("Cat", branch("cat", List.of("kind"), false, "meow"));
        schemas.put("Dog", branch(null, List.of("kind"), false, "bark"));
        Map<String, Object> pet = Map.of(
                "oneOf", List.of(ref("Cat"), ref("Dog")),
                "discriminator", Map.of("propertyName", "kind"));

        OpenApiOneOfDiscriminator.Info info = OpenApiOneOfDiscriminator.find(pet, spec(schemas));

        assertNotNull(info);
        assertEquals(List.of("cat", "Dog"), info.allValues());
    }

    @Test
    void returnsNullWithoutDiscriminatorOrWhenBranchLacksProperty() {
        Map<String, Object> schemas = new LinkedHashMap<>();
        schemas.put("Cat", branch("cat", List.of("kind"), false, "meow"));
        schemas.put("Other", Map.of("type", "object", "properties", Map.of("x", Map.of("type", "string"))));

        assertNull(OpenApiOneOfDiscriminator.find(
                Map.of("oneOf", List.of(ref("Cat"))), spec(schemas)));
        assertNull(OpenApiOneOfDiscriminator.find(
                Map.of("oneOf", List.of(ref("Cat"), ref("Other")),
                        "discriminator", Map.of("propertyName", "kind")), spec(schemas)));
    }

    @Test
    void returnsNullWhenDiscriminatorValueMapsToMultipleBranches() {
        Map<String, Object> schemas = new LinkedHashMap<>();
        schemas.put("Cat", branch("same", List.of("kind"), false, "meow"));
        schemas.put("Dog", branch("same", List.of("kind"), false, "bark"));
        Map<String, Object> pet = Map.of(
                "oneOf", List.of(ref("Cat"), ref("Dog")),
                "discriminator", Map.of("propertyName", "kind"));

        assertNull(OpenApiOneOfDiscriminator.find(pet, spec(schemas)));
    }
}
