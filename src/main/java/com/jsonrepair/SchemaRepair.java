package com.jsonrepair;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.networknt.schema.JsonSchema;
import com.networknt.schema.JsonSchemaFactory;
import com.networknt.schema.SchemaValidatorsConfig;
import com.networknt.schema.SpecVersion;
import com.networknt.schema.ValidationMessage;
import com.jsonrepair.utils.Constants;
import com.jsonrepair.utils.PatternProperties;
import java.util.*;

/**
 * Schema-guided repair and validation for parsed JSON values.
 * Mirrors schema_repair.py in the Python json_repair.
 */
public class SchemaRepair {

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    private final Object rootSchema;
    private final List<Map<String, String>> log;
    private final String schemaRepairMode;
    private final Map<Integer, JsonSchema> validatorCache = new HashMap<>();

    private static final Set<String> SUPPORTED_MODES = Set.of("standard", "salvage");

    public SchemaRepair(Object schema, List<Map<String, String>> log, String schemaRepairMode) {
        this.rootSchema = schema;
        this.log = log;
        this.schemaRepairMode = normalizeSchemaRepairMode(schemaRepairMode);
    }

    public static String normalizeSchemaRepairMode(String mode) {
        if (mode == null) return "standard";
        if ("standard".equals(mode)) return "standard";
        if ("salvage".equals(mode)) return "salvage";
        throw new IllegalArgumentException("schema_repair_mode must be one of: " + String.join(", ", SUPPORTED_MODES));
    }

    public String getSchemaRepairMode() {
        return schemaRepairMode;
    }

    public void log(String text, String path) {
        if (log != null) {
            Map<String, String> entry = new LinkedHashMap<>();
            entry.put("text", text);
            entry.put("context", path);
            log.add(entry);
        }
    }

    // ==================== Schema Resolution ====================

    @SuppressWarnings("unchecked")
    public Object resolveSchema(Object schema) {
        if (schema == null) {
            return Boolean.TRUE;
        }
        if (schema instanceof Boolean) {
            return schema;
        }
        if (!(schema instanceof Map)) {
            throw new IllegalArgumentException("Schema must be an object.");
        }
        Map<String, Object> schemaMap = (Map<String, Object>) schema;
        for (Object key : schemaMap.keySet()) {
            if (!(key instanceof String)) {
                throw new IllegalArgumentException("Schema keys must be strings.");
            }
        }
        // Resolve $ref
        while (schemaMap.containsKey("$ref")) {
            String ref = (String) schemaMap.get("$ref");
            Object resolved = resolveRef(ref);
            if (resolved instanceof Boolean) {
                return resolved;
            }
            schemaMap = (Map<String, Object>) resolved;
        }
        return schemaMap;
    }

    // ==================== Validation ====================

    @SuppressWarnings("unchecked")
    public boolean isValid(Object value, Object schema) {
        Object resolved = resolveSchema(schema);
        if (resolved == Boolean.TRUE) return true;
        if (resolved == Boolean.FALSE) return false;
        Map<String, Object> schemaMap = (Map<String, Object>) resolved;
        JsonSchema validator = getValidator(schemaMap);
        JsonNode node = OBJECT_MAPPER.valueToTree(value);
        return validator.validate(node).isEmpty();
    }

    @SuppressWarnings("unchecked")
    public void validate(Object value, Object schema) {
        Object resolved = resolveSchema(schema);
        if (resolved == Boolean.TRUE) return;
        if (resolved == Boolean.FALSE) throw new IllegalArgumentException("Schema does not allow any values.");
        Map<String, Object> schemaMap = (Map<String, Object>) resolved;
        JsonSchema validator = getValidator(schemaMap);
        JsonNode node = OBJECT_MAPPER.valueToTree(value);
        Set<ValidationMessage> errors = validator.validate(node);
        if (!errors.isEmpty()) {
            throw new IllegalArgumentException(errors.iterator().next().getMessage());
        }
    }

    // ==================== Schema Type Checks ====================

    @SuppressWarnings("unchecked")
    public boolean isObjectSchema(Object schema) {
        Object resolved = resolveSchema(schema);
        if (!(resolved instanceof Map)) return false;
        Map<String, Object> schemaMap = (Map<String, Object>) resolved;
        Object schemaType = schemaMap.get("type");
        if ("object".equals(schemaType)) return true;
        if (schemaType instanceof List && ((List<String>) schemaType).contains("object")) return true;
        return schemaMap.containsKey("properties") || schemaMap.containsKey("patternProperties") ||
                schemaMap.containsKey("additionalProperties") || schemaMap.containsKey("required");
    }

    @SuppressWarnings("unchecked")
    public boolean isArraySchema(Object schema) {
        Object resolved = resolveSchema(schema);
        if (!(resolved instanceof Map)) return false;
        Map<String, Object> schemaMap = (Map<String, Object>) resolved;
        Object schemaType = schemaMap.get("type");
        if ("array".equals(schemaType)) return true;
        if (schemaType instanceof List && ((List<String>) schemaType).contains("array")) return true;
        return schemaMap.containsKey("items");
    }

    @SuppressWarnings("unchecked")
    private boolean allowsSchemaType(Map<String, Object> schema, String schemaType) {
        Object declaredType = schema.get("type");
        if (declaredType instanceof String) return declaredType.equals(schemaType);
        if (declaredType instanceof List) return ((List<String>) declaredType).contains(schemaType);
        if ("object".equals(schemaType)) return isObjectSchema(schema);
        return isArraySchema(schema);
    }

    private boolean canSalvageListAsObject(Map<String, Object> schema) {
        return allowsSchemaType(schema, "object") && !allowsSchemaType(schema, "array");
    }

    // ==================== Main repair entry ====================

    @SuppressWarnings("unchecked")
    public Object repairValue(Object value, Object schema, String path) {
        Object resolved = resolveSchema(schema);
        if (resolved == Boolean.TRUE) {
            return normalizeMissingValues(value);
        }
        if (resolved == Boolean.FALSE) {
            throw new IllegalArgumentException("Schema does not allow any values.");
        }
        Map<String, Object> schemaMap = (Map<String, Object>) resolved;
        if (schemaMap.isEmpty()) {
            return normalizeMissingValues(value);
        }

        if (value == Constants.MISSING_VALUE) {
            return fillMissing(schemaMap, path);
        }

        // allOf
        if (schemaMap.containsKey("allOf")) {
            Object allOfVal = schemaMap.get("allOf");
            if (!(allOfVal instanceof List)) {
                return normalizeMissingValues(value);
            }
            List<Map<String, Object>> subschemas = (List<Map<String, Object>>) allOfVal;
            if (subschemas == null || subschemas.isEmpty()) {
                return normalizeMissingValues(value);
            }
            Object repaired = repairValue(value, subschemas.get(0), path);
            for (int i = 1; i < subschemas.size(); i++) {
                repaired = repairValue(repaired, subschemas.get(i), path);
            }
            return repaired;
        }

        // oneOf / anyOf
        if (schemaMap.containsKey("oneOf")) {
            Object oneOfVal = schemaMap.get("oneOf");
            if (!(oneOfVal instanceof List)) {
                return normalizeMissingValues(value);
            }
            return repairUnion(value, (List<Object>) oneOfVal, path);
        }
        if (schemaMap.containsKey("anyOf")) {
            Object anyOfVal = schemaMap.get("anyOf");
            if (!(anyOfVal instanceof List)) {
                return normalizeMissingValues(value);
            }
            return repairUnion(value, (List<Object>) anyOfVal, path);
        }

        Object expectedType = schemaMap.get("type");
        if (expectedType == null) {
            if (isObjectSchema(schemaMap)) {
                expectedType = "object";
            } else if (isArraySchema(schemaMap)) {
                expectedType = "array";
            }
        }

        Object repaired;
        if (expectedType instanceof List) {
            return repairTypeUnion(value, (List<String>) expectedType, schemaMap, path);
        } else if ("object".equals(expectedType)) {
            repaired = repairObject(value, schemaMap, path);
        } else if ("array".equals(expectedType)) {
            repaired = repairArray(value, schemaMap, path);
        } else if (expectedType instanceof String) {
            repaired = coerceScalar(value, (String) expectedType, path);
        } else {
            repaired = normalizeMissingValues(value);
        }

        return applyEnumConst(repaired, schemaMap, path);
    }

    // ==================== Union Repair ====================

    @SuppressWarnings("unchecked")
    private Object repairUnion(Object value, List<Object> schemas, String path) {
        IllegalArgumentException lastError = null;
        for (Object subschema : schemas) {
            try {
                Object candidate = repairValue(deepCopy(value), subschema, path);
                validate(candidate, subschema);
                return candidate;
            } catch (IllegalArgumentException e) {
                lastError = e;
            }
        }
        if (lastError != null) throw lastError;
        throw new IllegalArgumentException("No schema matched the value.");
    }

    @SuppressWarnings("unchecked")
    private Object repairTypeUnion(Object value, List<String> types, Map<String, Object> schema, String path) {
        IllegalArgumentException lastError = null;
        for (String schemaType : types) {
            Map<String, Object> branchSchema = new HashMap<>(schema);
            branchSchema.put("type", schemaType);
            try {
                Object candidate = repairByType(deepCopy(value), schemaType, schema, path);
                candidate = applyEnumConst(candidate, branchSchema, path);
                validate(candidate, branchSchema);
                return candidate;
            } catch (IllegalArgumentException e) {
                lastError = e;
            }
        }
        if (lastError != null) throw lastError;
        throw new IllegalArgumentException("No schema type matched the value.");
    }

    private Object repairByType(Object value, String schemaType, Map<String, Object> schema, String path) {
        return switch (schemaType) {
            case "array" -> repairArray(value, schema, path);
            case "object" -> repairObject(value, schema, path);
            default -> coerceScalar(value, schemaType, path);
        };
    }

    // ==================== Array Repair ====================

    @SuppressWarnings("unchecked")
    private Object repairArray(Object value, Map<String, Object> schema, String path) {
        List<Object> items;
        if (value instanceof List) {
            items = new ArrayList<>((List<Object>) value);
        } else {
            log("Wrapped value in array to match schema", path);
            items = new ArrayList<>();
            items.add(normalizeMissingValues(value));
        }

        boolean salvageMode = "salvage".equals(schemaRepairMode);
        ParserSchema.ArraySchemaConfig schemaConfig = ParserSchema.arraySchemaConfig(schema);

        if (schemaConfig.itemsSchema() != null) {
            if (schemaConfig.itemsSchema() instanceof List itemSchemas) {
                List<Object> repairedItems = new ArrayList<>();
                for (int idx = 0; idx < itemSchemas.size(); idx++) {
                    if (idx >= items.size()) break;
                    String itemPath = path + "[" + idx + "]";
                    Object itemSchema = itemSchemas.get(idx);
                    Object[] result = repairOrDrop(items.get(idx), itemSchema, itemPath, salvageMode);
                    boolean keepItem = (boolean) result[0];
                    Object repairedValue = result[1];
                    if (keepItem) repairedItems.add(repairedValue);
                }
                if (items.size() > itemSchemas.size()) {
                    List<Object> tail = items.subList(itemSchemas.size(), items.size());
                    Object additionalItems = schemaConfig.additionalItems();
                    if (additionalItems instanceof Map) {
                        int offset = itemSchemas.size();
                        for (Object item : tail) {
                            String itemPath = path + "[" + offset + "]";
                            Object[] result = repairOrDrop(item, additionalItems, itemPath, salvageMode);
                            boolean keepItem = (boolean) result[0];
                            if (keepItem) repairedItems.add(result[1]);
                            offset++;
                        }
                    } else if (additionalItems == Boolean.TRUE || additionalItems == null) {
                        for (Object item : tail) {
                            repairedItems.add(normalizeMissingValues(item));
                        }
                    } else {
                        for (int offset = 0; offset < tail.size(); offset++) {
                            log("Dropped extra array item not covered by schema", path + "[" + (itemSchemas.size() + offset) + "]");
                        }
                    }
                }
                items = repairedItems;
            } else if (schemaConfig.itemsSchema() instanceof Map) {
                List<Object> repairedItems = new ArrayList<>();
                for (int idx = 0; idx < items.size(); idx++) {
                    String itemPath = path + "[" + idx + "]";
                    Object[] result = repairOrDrop(items.get(idx), schemaConfig.itemsSchema(), itemPath, salvageMode);
                    boolean keepItem = (boolean) result[0];
                    if (keepItem) repairedItems.add(result[1]);
                }
                items = repairedItems;
            }
        }

        Object minItems = schema.get("minItems");
        if (minItems instanceof Number mn && items.size() < mn.intValue()) {
            throw new IllegalArgumentException("Array at " + path + " does not meet minItems.");
        }
        return items;
    }

    private Object[] repairOrDrop(Object rawItem, Object itemSchema, String itemPath, boolean salvageMode) {
        try {
            return new Object[] {true, repairValue(rawItem, itemSchema, itemPath)};
        } catch (IllegalArgumentException e) {
            if (!salvageMode) throw e;
            log("Dropped invalid array item while salvaging", itemPath);
            return new Object[] {false, null};
        }
    }

    // ==================== Object Repair ====================

    @SuppressWarnings("unchecked")
    private Object repairObject(Object value, Map<String, Object> schema, String path) {
        // Salvage: map list to object
        if ("salvage".equals(schemaRepairMode) && value instanceof List && canSalvageListAsObject(schema)) {
            List<Object> listValue = (List<Object>) value;
            Object mapped = mapListToObject(listValue, schema, path);
            if (mapped != null) {
                value = mapped;
            } else if ("$".equals(path) && listValue.size() == 1 &&
                    listValue.get(0) instanceof Map) {
                value = listValue.get(0);
                log("Unwrapped single-item root array to object while salvaging", path);
            }
        }

        if (!(value instanceof Map)) {
            throw new IllegalArgumentException("Expected object at " + path + ", got " + value.getClass().getSimpleName());
        }

        Map<String, Object> original = (Map<String, Object>) value;
        ParserSchema.ObjectSchemaConfig schemaConfig = ParserSchema.objectSchemaConfig(schema);

        // Salvage: fill missing required properties
        if ("salvage".equals(schemaRepairMode) && schemaConfig.required() != null && !schemaConfig.required().isEmpty()) {
            Map<String, Object> valueWithFills = new LinkedHashMap<>(original);
            for (String key : schemaConfig.required()) {
                if (valueWithFills.containsKey(key)) continue;
                Object propSchema = schemaConfig.properties().get(key);
                if (propSchema == null) continue;
                String keyPath = path + "." + key;
                Object[] filled = fillMissingRequiredForSalvage(propSchema, keyPath);
                if ((boolean) filled[0]) {
                    valueWithFills.put(key, filled[1]);
                    log("Filled missing required property while salvaging", keyPath);
                }
            }
            original = valueWithFills;
        }

        // Check missing required
        List<String> missingRequired = new ArrayList<>();
        if (schemaConfig.required() != null) {
            for (String key : schemaConfig.required()) {
                if (!original.containsKey(key)) missingRequired.add(key);
            }
        }
        if (!missingRequired.isEmpty()) {
            throw new IllegalArgumentException("Missing required properties at " + path + ": " + String.join(", ", missingRequired));
        }

        Map<String, Object> repaired = new LinkedHashMap<>();

        // Process schema properties
        for (Map.Entry<String, Object> propEntry : schemaConfig.properties().entrySet()) {
            String key = propEntry.getKey();
            String keyPath = path + "." + key;
            Object propSchema = propEntry.getValue();
            if (original.containsKey(key)) {
                repaired.put(key, repairValue(original.get(key), propSchema, keyPath));
            } else if (propSchema instanceof Map propMap && propMap.containsKey("default") &&
                    (schemaConfig.required() == null || !schemaConfig.required().contains(key))) {
                repaired.put(key, copyJsonValue(propMap.get("default"), keyPath, "default"));
                log("Inserted default value for missing property", keyPath);
            }
        }

        // Process remaining keys
        for (Map.Entry<String, Object> entry : original.entrySet()) {
            String key = entry.getKey();
            if (schemaConfig.properties().containsKey(key)) continue;
            String keyPath = path + "." + key;
            Object rawValue = entry.getValue();

            // patternProperties
            boolean matchedByPattern = false;
            if (schemaConfig.patternProperties() != null && !schemaConfig.patternProperties().isEmpty()) {
                PatternProperties.MatchResult result = PatternProperties.matchPatternProperties(
                        schemaConfig.patternProperties(), key);
                for (String pattern : result.unsupportedPatterns()) {
                    log("Skipped unsupported patternProperties regex '" + pattern + "'", keyPath);
                }
                if (!result.matchedSchemas().isEmpty()) {
                    Object repairedValue = repairValue(rawValue, result.matchedSchemas().get(0), keyPath);
                    for (int i = 1; i < result.matchedSchemas().size(); i++) {
                        repairedValue = repairValue(repairedValue, result.matchedSchemas().get(i), keyPath);
                    }
                    repaired.put(key, repairedValue);
                    matchedByPattern = true;
                }
            }
            if (matchedByPattern) continue;

            // additionalProperties
            Object additionalProps = schemaConfig.additionalProperties();
            if (additionalProps instanceof Map) {
                repaired.put(key, repairValue(rawValue, additionalProps, keyPath));
            } else if (additionalProps == Boolean.TRUE || additionalProps == null) {
                repaired.put(key, normalizeMissingValues(rawValue));
            } else {
                log("Dropped extra property not covered by schema", keyPath);
            }
        }

        // Check minProperties
        Object minProps = schema.get("minProperties");
        if (minProps instanceof Number mpn && repaired.size() < mpn.intValue()) {
            throw new IllegalArgumentException("Object at " + path + " does not meet minProperties.");
        }

        return repaired;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> mapListToObject(List<Object> value, Map<String, Object> schema, String path) {
        Object propertiesObj = schema.get("properties");
        if (!(propertiesObj instanceof Map)) return null;

        Map<String, Object> properties = (Map<String, Object>) propertiesObj;
        if (properties.isEmpty()) return null;

        List<String> keys = new ArrayList<>(properties.keySet());
        if (value.size() != keys.size()) return null;

        Map<String, Object> mapped = new LinkedHashMap<>();
        for (int idx = 0; idx < keys.size(); idx++) {
            String key = keys.get(idx);
            String keyPath = path + "." + key;
            try {
                mapped.put(key, repairValue(value.get(idx), properties.get(key), keyPath));
            } catch (IllegalArgumentException e) {
                return null;
            }
        }
        log("Mapped array to object by schema property order", path);
        return mapped;
    }

    // ==================== Fill Missing ====================

    @SuppressWarnings("unchecked")
    private Object[] fillMissingRequiredForSalvage(Object schema, String path) {
        Object resolved = resolveSchema(schema);
        if (!(resolved instanceof Map)) return new Object[] {false, ""};
        Map<String, Object> resolvedMap = (Map<String, Object>) resolved;

        if (resolvedMap.containsKey("default")) {
            return new Object[] {true, copyJsonValue(resolvedMap.get("default"), path, "default")};
        }
        if (resolvedMap.containsKey("const")) {
            return new Object[] {true, copyJsonValue(resolvedMap.get("const"), path, "const")};
        }
        Object enumValues = resolvedMap.get("enum");
        if (enumValues instanceof List && !((List<?>) enumValues).isEmpty()) {
            return new Object[] {true, copyJsonValue(((List<?>) enumValues).get(0), path, "enum")};
        }

        Object expectedType = resolvedMap.get("type");
        if (expectedType == null) {
            if (isArraySchema(resolvedMap)) expectedType = "array";
            else if (isObjectSchema(resolvedMap)) expectedType = "object";
        }

        if ("array".equals(expectedType)) {
            Object minItems = resolvedMap.get("minItems");
            if (minItems == null || (minItems instanceof Number && ((Number) minItems).intValue() == 0)) {
                return new Object[] {true, new ArrayList<>()};
            }
        }
        if ("object".equals(expectedType)) {
            Object minProps = resolvedMap.get("minProperties");
            if (minProps == null || (minProps instanceof Number && ((Number) minProps).intValue() == 0)) {
                return new Object[] {true, new LinkedHashMap<>()};
            }
        }
        if ("string".equals(expectedType)) {
            return new Object[] {true, ""};
        }
        if ("integer".equals(expectedType) || "number".equals(expectedType)) {
            return new Object[] {true, 0};
        }
        if ("boolean".equals(expectedType)) {
            return new Object[] {true, false};
        }
        if ("null".equals(expectedType)) {
            return new Object[] {true, null};
        }

        return new Object[] {false, ""};
    }

    @SuppressWarnings("unchecked")
    private Object fillMissing(Map<String, Object> schema, String path) {
        if (schema.containsKey("const")) {
            log("Filled missing value with const", path);
            return copyJsonValue(schema.get("const"), path, "const");
        }
        if (schema.containsKey("enum")) {
            List<?> enumValues = (List<?>) schema.get("enum");
            if (enumValues == null || enumValues.isEmpty()) {
                throw new IllegalArgumentException("Enum at " + path + " has no values.");
            }
            log("Filled missing value with first enum value", path);
            return copyJsonValue(enumValues.get(0), path, "enum");
        }
        if (schema.containsKey("default")) {
            log("Filled missing value with default", path);
            return copyJsonValue(schema.get("default"), path, "default");
        }

        Object expectedType = schema.get("type");
        if (expectedType instanceof List expectedTypes) {
            for (Object t : expectedTypes) {
                try {
                    Map<String, Object> branchSchema = new HashMap<>(schema);
                    branchSchema.put("type", t);
                    return fillMissing(branchSchema, path);
                } catch (IllegalArgumentException ignored) {}
            }
            throw new IllegalArgumentException("Cannot infer missing value at " + path + ".");
        }

        if (expectedType == null) {
            if (isObjectSchema(schema)) expectedType = "object";
            else if (isArraySchema(schema)) expectedType = "array";
        }

        if ("string".equals(expectedType)) {
            log("Filled missing value with empty string", path);
            return "";
        }
        if ("integer".equals(expectedType) || "number".equals(expectedType)) {
            log("Filled missing value with 0", path);
            return 0;
        }
        if ("boolean".equals(expectedType)) {
            log("Filled missing value with false", path);
            return false;
        }
        if ("array".equals(expectedType)) {
            Object minItems = schema.get("minItems");
            if (minItems instanceof Number && ((Number) minItems).intValue() > 0) {
                throw new IllegalArgumentException("Array at " + path + " requires at least " + minItems + " items.");
            }
            log("Filled missing value with empty array", path);
            return new ArrayList<>();
        }
        if ("object".equals(expectedType)) {
            Object minProps = schema.get("minProperties");
            if (minProps instanceof Number && ((Number) minProps).intValue() > 0) {
                throw new IllegalArgumentException("Object at " + path + " requires at least " + minProps + " properties.");
            }
            log("Filled missing value with empty object", path);
            return new LinkedHashMap<>();
        }
        if ("null".equals(expectedType)) {
            log("Filled missing value with null", path);
            return null;
        }

        throw new IllegalArgumentException("Cannot infer missing value at " + path + ".");
    }

    // ==================== Coercion ====================

    private Object coerceScalar(Object value, String schemaType, String path) {
        return switch (schemaType) {
            case "string" -> coerceString(value, path);
            case "integer" -> coerceInteger(value, path);
            case "number" -> coerceNumber(value, path);
            case "boolean" -> coerceBoolean(value, path);
            case "null" -> coerceNull(value, path);
            default -> throw new IllegalArgumentException("Unsupported schema type " + schemaType + " at " + path + ".");
        };
    }

    private Object coerceString(Object value, String path) {
        if (value instanceof String) return value;
        if (value instanceof Number && !(value instanceof Boolean)) {
            log("Coerced number to string", path);
            return value.toString();
        }
        throw new IllegalArgumentException("Expected string at " + path + ".");
    }

    private Object coerceInteger(Object value, String path) {
        if (value instanceof Boolean) throw new IllegalArgumentException("Expected integer at " + path + ".");
        if (value instanceof Integer) return value;
        if (value instanceof Long) return ((Long) value).intValue();
        if (value instanceof Number num) {
            double d = num.doubleValue();
            if (d == Math.floor(d) && !Double.isInfinite(d)) {
                log("Coerced number to integer", path);
                return (int) d;
            }
            throw new IllegalArgumentException("Expected integer at " + path + ".");
        }
        if (value instanceof String s) {
            try {
                int intVal = Integer.parseInt(s);
                log("Coerced string to integer", path);
                return intVal;
            } catch (NumberFormatException ignored) {}
            try {
                double num = Double.parseDouble(s);
                if (num == Math.floor(num) && !Double.isInfinite(num)) {
                    log("Coerced number to integer", path);
                    return (int) num;
                }
            } catch (NumberFormatException ignored) {}
            throw new IllegalArgumentException("Expected integer at " + path + ".");
        }
        throw new IllegalArgumentException("Expected integer at " + path + ".");
    }

    private Object coerceNumber(Object value, String path) {
        if (value instanceof Boolean) throw new IllegalArgumentException("Expected number at " + path + ".");
        if (value instanceof Number) return value;
        if (value instanceof String s) {
            try {
                double d = Double.parseDouble(s);
                log("Coerced string to number", path);
                return d;
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException("Expected number at " + path + ".");
            }
        }
        throw new IllegalArgumentException("Expected number at " + path + ".");
    }

    private Object coerceBoolean(Object value, String path) {
        if (value instanceof Boolean) return value;
        if (value instanceof String s) {
            String lower = s.toLowerCase();
            if (Set.of("true", "yes", "y", "on", "1").contains(lower)) {
                log("Coerced string to boolean", path);
                return true;
            }
            if (Set.of("false", "no", "n", "off", "0").contains(lower)) {
                log("Coerced string to boolean", path);
                return false;
            }
        }
        if (value instanceof Number num && !(value instanceof Boolean)) {
            double d = num.doubleValue();
            if (d == 0 || d == 1) {
                log("Coerced number to boolean", path);
                return d != 0;
            }
        }
        throw new IllegalArgumentException("Expected boolean at " + path + ".");
    }

    private Object coerceNull(Object value, String path) {
        if (value == null) return null;
        throw new IllegalArgumentException("Expected null at " + path + ".");
    }

    // ==================== Enum/Const ====================

    private Object applyEnumConst(Object value, Map<String, Object> schema, String path) {
        if (schema.containsKey("const")) {
            Object constValue = schema.get("const");
            if (!Objects.equals(value, constValue)) {
                throw new IllegalArgumentException("Value at " + path + " does not match const.");
            }
        }
        if (schema.containsKey("enum")) {
            List<?> enumValues = (List<?>) schema.get("enum");
            if (!enumValues.contains(value)) {
                throw new IllegalArgumentException("Value at " + path + " does not match enum.");
            }
        }
        return value;
    }

    // ==================== $ref Resolution ====================

    @SuppressWarnings("unchecked")
    private Object resolveRef(String ref) {
        if (!ref.startsWith("#/")) {
            throw new IllegalArgumentException("Unsupported $ref: " + ref);
        }
        String path = ref.substring("#/".length());
        String[] parts = path.split("/");
        Object current = rootSchema;
        for (String part : parts) {
            part = part.replace("~1", "/").replace("~0", "~");
            if (!(current instanceof Map) || !((Map<String, Object>) current).containsKey(part)) {
                throw new IllegalArgumentException("Unresolvable $ref: " + ref);
            }
            current = ((Map<String, Object>) current).get(part);
        }
        if (current instanceof Map || current instanceof Boolean) {
            return current;
        }
        throw new IllegalArgumentException("Unresolvable $ref: " + ref);
    }

    // ==================== Value Copy/Clone ====================

    @SuppressWarnings("unchecked")
    public Object copyJsonValue(Object value, String path, String label) {
        if (value == null || value instanceof String || value instanceof Number || value instanceof Boolean) {
            return value;
        }
        if (value instanceof List<?> list) {
            List<Object> copied = new ArrayList<>();
            for (int idx = 0; idx < list.size(); idx++) {
                copied.add(copyJsonValue(list.get(idx), path + "[" + idx + "]", label));
            }
            return copied;
        }
        if (value instanceof Map<?, ?> map) {
            Map<String, Object> copied = new LinkedHashMap<>();
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                if (!(entry.getKey() instanceof String)) {
                    throw new IllegalArgumentException(capitalize(label) + " value at " + path + " contains a non-string key.");
                }
                copied.put((String) entry.getKey(), copyJsonValue(entry.getValue(), path + "." + entry.getKey(), label));
            }
            return copied;
        }
        throw new IllegalArgumentException(capitalize(label) + " value at " + path + " is not JSON compatible.");
    }

    private static String capitalize(String s) {
        if (s == null || s.isEmpty()) return s;
        return Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    @SuppressWarnings("unchecked")
    public static Object normalizeMissingValues(Object value) {
        if (value == Constants.MISSING_VALUE) return "";
        if (value instanceof Map<?, ?> map) {
            Map<String, Object> normalized = new LinkedHashMap<>();
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                if (!(entry.getKey() instanceof String)) {
                    throw new IllegalArgumentException("Object keys must be strings.");
                }
                normalized.put((String) entry.getKey(), normalizeMissingValues(entry.getValue()));
            }
            return normalized;
        }
        if (value instanceof List<?> list) {
            List<Object> normalized = new ArrayList<>();
            for (Object item : list) {
                normalized.add(normalizeMissingValues(item));
            }
            return normalized;
        }
        if (value == null || value instanceof String || value instanceof Number || value instanceof Boolean) {
            return value;
        }
        throw new IllegalArgumentException("Value is not JSON compatible.");
    }

    // ==================== Validator Cache ====================

    private JsonSchema getValidator(Map<String, Object> schema) {
        int cacheKey = System.identityHashCode(schema);
        JsonSchema cached = validatorCache.get(cacheKey);
        if (cached != null) return cached;

        Map<String, Object> prepared = prepareSchemaForValidation(schema);
        JsonNode schemaNode = OBJECT_MAPPER.valueToTree(prepared);
        JsonSchemaFactory factory = JsonSchemaFactory.getInstance(SpecVersion.VersionFlag.V7);
        SchemaValidatorsConfig config = new SchemaValidatorsConfig();
        JsonSchema validator = factory.getSchema(schemaNode, config);
        validatorCache.put(cacheKey, validator);
        return validator;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> prepareSchemaForValidation(Map<String, Object> schema) {
        ObjectNode normalized = (ObjectNode) prepareSchemaNode(OBJECT_MAPPER.valueToTree(schema));

        JsonNode items = normalized.get("items");
        if (items != null && items.isArray()) {
            normalized.remove("items");
            normalized.set("prefixItems", items);
            JsonNode additionalItems = normalized.remove("additionalItems");
            if (additionalItems != null && additionalItems.isBoolean() && !additionalItems.asBoolean()) {
                normalized.put("items", false);
            } else if (additionalItems != null && additionalItems.isObject()) {
                normalized.set("items", additionalItems);
            }
        }

        return OBJECT_MAPPER.convertValue(normalized, Map.class);
    }

    private JsonNode prepareSchemaNode(JsonNode node) {
        if (node instanceof ObjectNode obj) {
            ObjectNode result = OBJECT_MAPPER.createObjectNode();
            obj.fieldNames().forEachRemaining(key -> {
                result.set(key, prepareSchemaNode(obj.get(key)));
            });
            return result;
        }
        if (node instanceof ArrayNode arr) {
            ArrayNode result = OBJECT_MAPPER.createArrayNode();
            for (JsonNode child : arr) {
                result.add(prepareSchemaNode(child));
            }
            return result;
        }
        return node;
    }

    // ==================== Deep Copy ====================

    private static Object deepCopy(Object value) {
        if (value == null || value instanceof String || value instanceof Number || value instanceof Boolean) {
            return value;
        }
        if (value instanceof List<?> list) {
            List<Object> copy = new ArrayList<>(list.size());
            for (Object item : list) {
                copy.add(deepCopy(item));
            }
            return copy;
        }
        if (value instanceof Map<?, ?> map) {
            Map<String, Object> copy = new LinkedHashMap<>();
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                if (!(entry.getKey() instanceof String key)) continue;
                copy.put(key, deepCopy(entry.getValue()));
            }
            return copy;
        }
        return value;
    }
}
