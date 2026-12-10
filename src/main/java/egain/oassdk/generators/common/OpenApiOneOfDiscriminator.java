package egain.oassdk.generators.common;

import egain.oassdk.Util;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Detects {@code oneOf} schemas with a {@code discriminator} so generators can merge the branches into one
 * model while applying each branch's {@code required} and {@code additionalProperties: false} rules only when
 * the discriminator property selects that branch.
 */
public final class OpenApiOneOfDiscriminator {

    private OpenApiOneOfDiscriminator() {
    }

    /**
     * One {@code oneOf} branch.
     *
     * @param schemaName     component schema name of the branch, or {@code null} for an inline branch
     * @param values         discriminator values that select this branch
     * @param propertyNames  all properties the branch declares
     * @param required       properties the branch requires
     * @param closed         {@code additionalProperties: false} on the branch
     */
    public record Variant(
            String schemaName,
            List<String> values,
            Set<String> propertyNames,
            List<String> required,
            boolean closed) {
    }

    /**
     * @param propertyName discriminator property (e.g. {@code eventType})
     * @param variants     branches in {@code oneOf} order
     */
    public record Info(String propertyName, List<Variant> variants) {

        /** All discriminator values in branch order, without duplicates. */
        public List<String> allValues() {
            Set<String> values = new LinkedHashSet<>();
            for (Variant v : variants) {
                values.addAll(v.values());
            }
            return new ArrayList<>(values);
        }

        /** Properties that every branch requires (safe to enforce with field-level {@code @NotNull}). */
        public Set<String> requiredInEveryVariant() {
            Set<String> common = null;
            for (Variant v : variants) {
                if (common == null) {
                    common = new LinkedHashSet<>(v.required());
                } else {
                    common.retainAll(v.required());
                }
            }
            return common == null ? Set.of() : common;
        }
    }

    /**
     * @return discriminator metadata, or {@code null} when {@code schema} is not a {@code oneOf} with a
     * {@code discriminator.propertyName} whose branches all resolve to object schemas declaring that property,
     * or when one discriminator value would select more than one branch
     */
    public static Info find(Map<String, Object> schema, Map<String, Object> spec) {
        if (schema == null || !schema.containsKey("oneOf")) {
            return null;
        }
        Map<String, Object> discriminator = Util.asStringObjectMap(schema.get("discriminator"));
        if (discriminator == null || !(discriminator.get("propertyName") instanceof String propertyName)
                || propertyName.isEmpty()) {
            return null;
        }
        List<Map<String, Object>> branches = Util.asStringObjectMapList(schema.get("oneOf"));
        if (branches == null || branches.isEmpty()) {
            return null;
        }
        Map<String, String> mapping = mappingValueToSchemaName(discriminator);

        Map<String, Object> siblingProperties = new LinkedHashMap<>();
        List<String> siblingRequired = new ArrayList<>();
        Map<String, Object> siblingProps = Util.asStringObjectMap(schema.get("properties"));
        if (siblingProps != null) {
            siblingProperties.putAll(siblingProps);
        }
        List<String> siblingReq = Util.asStringList(schema.get("required"));
        if (siblingReq != null) {
            siblingRequired.addAll(siblingReq);
        }

        List<Variant> variants = new ArrayList<>();
        Set<String> seenValues = new LinkedHashSet<>();
        for (Map<String, Object> branch : branches) {
            if (branch == null) {
                return null;
            }
            Map<String, Object> props = new LinkedHashMap<>(siblingProperties);
            List<String> required = new ArrayList<>(siblingRequired);
            Map<Object, Boolean> visited = new IdentityHashMap<>();
            visited.put(schema, Boolean.TRUE);
            OpenApiSchemaUtils.mergeSchemaProperties(branch, props, required, spec, visited, 0);
            if (!props.containsKey(propertyName)) {
                return null;
            }
            String schemaName = OpenApiSchemaUtils.getSchemaNameFromRef(branch);
            List<String> values = discriminatorValues(schemaName, props.get(propertyName), mapping);
            if (values.isEmpty()) {
                return null;
            }
            for (String value : values) {
                if (!seenValues.add(value)) {
                    return null;
                }
            }
            Map<String, Object> resolved = OpenApiSchemaUtils.resolveRefInSchema(branch, spec);
            boolean closed = resolved != null && Boolean.FALSE.equals(resolved.get("additionalProperties"));
            variants.add(new Variant(schemaName, values, new LinkedHashSet<>(props.keySet()),
                    List.copyOf(new LinkedHashSet<>(required)), closed));
        }
        return new Info(propertyName, List.copyOf(variants));
    }

    private static Map<String, String> mappingValueToSchemaName(Map<String, Object> discriminator) {
        Map<String, String> result = new LinkedHashMap<>();
        Map<String, Object> mapping = Util.asStringObjectMap(discriminator.get("mapping"));
        if (mapping == null) {
            return result;
        }
        for (Map.Entry<String, Object> e : mapping.entrySet()) {
            if (e.getValue() instanceof String target && !target.isEmpty()) {
                result.put(e.getKey(), target.substring(target.lastIndexOf('/') + 1));
            }
        }
        return result;
    }

    /**
     * Values from {@code discriminator.mapping} targeting the branch; else the branch's discriminator
     * property {@code enum}; else the schema name (OpenAPI implicit mapping).
     */
    private static List<String> discriminatorValues(String schemaName, Object discriminatorProperty,
                                                    Map<String, String> mapping) {
        List<String> values = new ArrayList<>();
        if (schemaName != null) {
            for (Map.Entry<String, String> e : mapping.entrySet()) {
                if (schemaName.equals(e.getValue())) {
                    values.add(e.getKey());
                }
            }
        }
        if (values.isEmpty()) {
            Map<String, Object> propSchema = Util.asStringObjectMap(discriminatorProperty);
            List<String> enumValues = propSchema != null ? Util.asStringList(propSchema.get("enum")) : null;
            if (enumValues != null) {
                values.addAll(enumValues);
            }
        }
        if (values.isEmpty() && schemaName != null) {
            values.add(schemaName);
        }
        return values;
    }
}
