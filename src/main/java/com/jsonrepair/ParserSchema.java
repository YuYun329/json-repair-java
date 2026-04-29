package com.jsonrepair;

import java.util.*;

/**
 * Schema configuration and resolution during parsing.
 * Mirrors parser_schema.py in the Python json_repair.
 */
public final class ParserSchema {

    public record ObjectSchemaConfig(
            Map<String, Object> properties,
            Map<String, Object> patternProperties,
            Object additionalProperties,
            Set<String> required) {
        public ObjectSchemaConfig {
            properties = properties != null ? properties : Collections.emptyMap();
            patternProperties = patternProperties != null ? patternProperties : Collections.emptyMap();
            required = required != null ? required : Collections.emptySet();
        }
    }

    public record ArraySchemaConfig(
            Object itemsSchema,
            Object additionalItems) {}

    private ParserSchema() {}

    /**
     * Resolve object schema for parsing with optional schema repair.
     * The schema param must already be resolved (via SchemaRepair.resolveSchema).
     */
    public static ResolvedObjectSchema resolveParserObjectSchema(
            SchemaRepair repairer,
            Map<String, Object> schema) {
        if (repairer == null || schema == null) {
            return new ResolvedObjectSchema(null, schema, null);
        }

        if (!repairer.isObjectSchema(schema)) {
            return new ResolvedObjectSchema(null, schema, null);
        }
        return new ResolvedObjectSchema(repairer, schema, objectSchemaConfig(schema));
    }

    /**
     * Resolve array schema for parsing with optional schema repair.
     * The schema param must already be resolved (via SchemaRepair.resolveSchema).
     */
    public static ResolvedArraySchema resolveParserArraySchema(
            SchemaRepair repairer,
            Map<String, Object> schema) {
        if (repairer == null || schema == null) {
            return new ResolvedArraySchema(null, schema, null);
        }

        if (!repairer.isArraySchema(schema)) {
            return new ResolvedArraySchema(null, schema, null);
        }
        return new ResolvedArraySchema(repairer, schema, arraySchemaConfig(schema));
    }

    public static ObjectSchemaConfig objectSchemaConfig(Map<String, Object> schema) {
        Object props = schema.get("properties");
        Map<String, Object> properties = props instanceof Map ? (Map<String, Object>) props : Collections.emptyMap();

        Object pp = schema.get("patternProperties");
        Map<String, Object> patternProperties = pp instanceof Map ? (Map<String, Object>) pp : Collections.emptyMap();

        Object req = schema.get("required");
        Set<String> required;
        if (req instanceof List) {
            required = new HashSet<>();
            for (Object r : (List<?>) req) {
                if (r instanceof String) required.add((String) r);
            }
        } else {
            required = Collections.emptySet();
        }

        return new ObjectSchemaConfig(properties, patternProperties, schema.get("additionalProperties"), required);
    }

    public static ArraySchemaConfig arraySchemaConfig(Map<String, Object> schema) {
        return new ArraySchemaConfig(schema.get("items"), schema.get("additionalItems"));
    }

    public record ResolvedObjectSchema(SchemaRepair repairer, Map<String, Object> schema, ObjectSchemaConfig config) {}
    public record ResolvedArraySchema(SchemaRepair repairer, Map<String, Object> schema, ArraySchemaConfig config) {}
}
