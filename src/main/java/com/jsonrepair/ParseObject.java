package com.jsonrepair;

import com.jsonrepair.utils.Constants;
import com.jsonrepair.utils.JsonContext;
import com.jsonrepair.utils.PatternProperties;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Parse JSON objects.
 * Mirrors parse_object.py in the Python json_repair.
 */
public final class ParseObject {

    private ParseObject() {}

    /**
     * Parse a JSON object {key: value, ...}.
     */
    public static Object parseObject(
            JsonParser self,
            Map<String, Object> schema,
            String path) {

        Map<String, Object> obj = new LinkedHashMap<>();
        int startIndex = self.getIndex();
        boolean parsingObjectValue = self.getContext().getCurrent() == JsonContext.ContextValues.OBJECT_VALUE;

        ParserSchema.ResolvedObjectSchema resolved = ParserSchema.resolveParserObjectSchema(
                self.getSchemaRepairer(), schema);
        SchemaRepair schemaRepairer = resolved.repairer();
        Map<String, Object> resolvedSchema = resolved.schema();
        ParserSchema.ObjectSchemaConfig schemaConfig = resolved.config();

        boolean foundClosingBrace = false;
        while (true) {
            Character ch = self.getCharAt();
            if (ch == null) {
                if (self.isStrict()) {
                    self.log("Missing closing brace in strict mode while parsing object, raising an error");
                    throw new IllegalArgumentException("Missing closing brace in strict mode while parsing object.");
                }
                break;
            }
            if (ch == '}') {
                foundClosingBrace = true;
                break;
            }

            self.skipWhitespaces();

            ch = self.getCharAt();
            if (ch != null && ch == ':') {
                self.log("While parsing an object we found a : before a key, ignoring");
                self.setIndex(self.getIndex() + 1);
            }

            ParseObjectKeyResult keyResult = parseObjectKey(self, obj);
            String key = keyResult.key();
            int rollbackIndex = keyResult.rollbackIndex();

            if (key != null && obj.containsKey(key)) {
                if (self.isStrict()) {
                    self.log("Duplicate key found in strict mode while parsing object, raising an error");
                    throw new IllegalArgumentException("Duplicate key found in strict mode while parsing object.");
                }
                if (self.getContext().getContext().contains(JsonContext.ContextValues.ARRAY) && !parsingObjectValue) {
                    if (shouldSplitDuplicateObject(self, rollbackIndex)) {
                        self.log("While parsing an object we found a duplicate key, closing the object here and rolling back the index");
                        splitObjectOnDuplicateKey(self, rollbackIndex);
                        break;
                    }
                    self.log("While parsing an object we found a duplicate key with a normal comma separator, keeping duplicate-key overwrite behavior");
                }
            }

            self.skipWhitespaces();
            ch = self.getCharAt();
            if (ch == null || ch == '}') continue;

            self.skipWhitespaces();
            ch = self.getCharAt();

            if (ch == ':') {
                self.setIndex(self.getIndex() + 1);
            } else if (ch != null) {
                if (self.isStrict()) {
                    self.log("Missing ':' after key in strict mode while parsing object, raising an error");
                    throw new IllegalArgumentException("Missing ':' after key in strict mode while parsing object.");
                }
                self.log("While parsing an object we missed a : after a key");
                // Don't advance index — let the value parser handle the current character
            }

            ResolvedPropertySchema propResult = resolveObjectPropertySchema(self, schemaRepairer, schemaConfig, key);
            Map<String, Object> propSchema = propResult.propSchema();
            List<Map<String, Object>> extraSchemas = propResult.extraSchemas();
            boolean dropProperty = propResult.dropProperty();

            String keyPath = path + "." + key;
            Object value = parseObjectValue(self, schemaRepairer, propSchema, keyPath);

            if (schemaRepairer != null) {
                for (Map<String, Object> extraSchema : extraSchemas) {
                    value = schemaRepairer.repairValue(value, extraSchema, keyPath);
                }
            }

            if (schemaRepairer == null && "".equals(value) && self.isStrict()) {
                Character prevCh = self.getCharAt(-1);
                if (prevCh == null || !Constants.STRING_DELIMITERS.contains(prevCh)) {
                    self.log("Parsed value is empty in strict mode while parsing object, raising an error");
                    throw new IllegalArgumentException("Parsed value is empty in strict mode while parsing object.");
                }
            }

            if (schemaRepairer == null || !dropProperty) {
                obj.put(key, value);
            } else {
                schemaRepairer.log("Dropped extra property not covered by schema", keyPath);
            }

            ch = self.getCharAt();
            if (ch != null && (ch == ',' || ch == '\'' || ch == '"')) {
                if (ch == ',' && self.isStrict()) {
                    int peekIdx = self.getIndex() + 1;
                    while (peekIdx < self.getJsonStr().length() && Character.isWhitespace(self.getJsonStr().charAt(peekIdx))) {
                        peekIdx++;
                    }
                    if (peekIdx < self.getJsonStr().length() && self.getJsonStr().charAt(peekIdx) == '}') {
                        self.log("Trailing comma found in strict mode while parsing object, raising an error");
                        throw new IllegalArgumentException("Trailing comma found in strict mode while parsing object.");
                    }
                }
                self.setIndex(self.getIndex() + 1);
            }
            ch = self.getCharAt();
            if (ch != null && ch == ']' && self.getContext().getContext().contains(JsonContext.ContextValues.ARRAY)) {
                self.log("While parsing an object we found a closing array bracket, closing the object here and rolling back the index");
                self.setIndex(self.getIndex() - 1);
                break;
            }
            self.skipWhitespaces();
        }

        self.setIndex(self.getIndex() + 1);

        EmptyObjectResult emptyResult = repairEmptyObjectResult(self, obj, startIndex, resolvedSchema, path, schemaRepairer);
        if (emptyResult.repaired()) {
            return emptyResult.value();
        }

        return completeObjectParse(self, obj, resolvedSchema, path, schemaRepairer, schemaConfig);
    }

    private static ParseObjectKeyResult parseObjectKey(JsonParser self, Map<String, Object> obj) {
        String key = "";
        int rollbackIndex = self.getIndex();
        self.getContext().set(JsonContext.ContextValues.OBJECT_KEY);
        try {
            while (self.getCharAt() != null) {
                rollbackIndex = self.getIndex();
                if (self.getCharAt() != null && self.getCharAt() == '[' && key.isEmpty()) {
                    if (mergeObjectArrayContinuation(self, obj)) continue;
                }

                Object rawKey = self.parseString();
                if (rawKey instanceof String s) {
                    key = s;
                }
                if (key.isEmpty()) {
                    self.skipWhitespaces();
                }
                Character nextForKey = self.getCharAt();
                if (!key.isEmpty() || (key.isEmpty() && nextForKey != null && (nextForKey == ':' || nextForKey == '}'))) {
                    if (key.isEmpty() && self.isStrict()) {
                        self.log("Empty key found in strict mode while parsing object, raising an error");
                        throw new IllegalArgumentException("Empty key found in strict mode while parsing object.");
                    }
                    break;
                }
            }
        } finally {
            self.getContext().reset();
        }
        return new ParseObjectKeyResult(key, rollbackIndex);
    }

    private static boolean shouldSplitDuplicateObject(JsonParser self, int rollbackIndex) {
        int lookbackIdx = rollbackIndex - self.getIndex() - 1;
        Character prevNonWhitespace = self.getCharAt(lookbackIdx);
        while (prevNonWhitespace != null && Character.isWhitespace(prevNonWhitespace)) {
            lookbackIdx--;
            prevNonWhitespace = self.getCharAt(lookbackIdx);
        }
        Character keyStartChar = self.getCharAt(rollbackIndex - self.getIndex());
        Character nextNonWhitespace = self.getCharAt(self.scrollWhitespaces(0));
        return !(keyStartChar != null && Constants.STRING_DELIMITERS.contains(keyStartChar) &&
                prevNonWhitespace != null && prevNonWhitespace == ',' &&
                nextNonWhitespace != null && nextNonWhitespace == ':');
    }

    private static void splitObjectOnDuplicateKey(JsonParser self, int rollbackIndex) {
        self.setIndex(rollbackIndex - 1);
        String jsonStr = self.getJsonStr();
        jsonStr = jsonStr.substring(0, self.getIndex() + 1) + "{" + jsonStr.substring(self.getIndex() + 1);
        self.setJsonStr(jsonStr);
    }

    @SuppressWarnings("unchecked")
    private static boolean mergeObjectArrayContinuation(JsonParser self, Map<String, Object> obj) {
        if (obj.isEmpty()) return false;
        String prevKey = (String) obj.keySet().toArray()[obj.size() - 1];
        if (prevKey == null || !(obj.get(prevKey) instanceof List) || self.isStrict()) {
            return false;
        }

        self.setIndex(self.getIndex() + 1);
        Object newArrayObj = self.parseArray(null, "$", ']');
        if (newArrayObj instanceof List<?> newArray) {
            List<Object> prevValue = (List<Object>) obj.get(prevKey);
            List<Integer> listLengths = new ArrayList<>();
            for (Object item : prevValue) {
                if (item instanceof List) {
                    listLengths.add(((List<?>) item).size());
                }
            }
            Integer expectedLen = null;
            if (!listLengths.isEmpty()) {
                boolean allSame = true;
                int first = listLengths.get(0);
                for (int len : listLengths) {
                    if (len != first) { allSame = false; break; }
                }
                if (allSame) expectedLen = first;
            }

            if (expectedLen != null) {
                List<Object> tail = new ArrayList<>();
                while (!prevValue.isEmpty() && !(prevValue.get(prevValue.size() - 1) instanceof List)) {
                    tail.add(prevValue.remove(prevValue.size() - 1));
                }
                if (!tail.isEmpty()) {
                    java.util.Collections.reverse(tail);
                    if (tail.size() % expectedLen == 0) {
                        self.log("While parsing an object we found row values without an inner array, grouping them into rows");
                        for (int i = 0; i < tail.size(); i += expectedLen) {
                            prevValue.add(new ArrayList<>(tail.subList(i, Math.min(i + expectedLen, tail.size()))));
                        }
                    } else {
                        prevValue.addAll(tail);
                    }
                }
                if (!newArray.isEmpty()) {
                    boolean allLists = true;
                    for (Object item : newArray) {
                        if (!(item instanceof List)) { allLists = false; break; }
                    }
                    if (allLists) {
                        self.log("While parsing an object we found additional rows, appending them without flattening");
                        prevValue.addAll((List<Object>) newArray);
                    } else {
                        prevValue.add(newArray);
                    }
                }
            } else {
                if (newArray.size() == 1 && newArray.get(0) instanceof List) {
                    prevValue.addAll((List<Object>) newArray.get(0));
                } else {
                    prevValue.addAll(newArray);
                }
            }
        }

        self.skipWhitespaces();
        Character ch = self.getCharAt();
        if (ch != null && ch == ',') {
            self.setIndex(self.getIndex() + 1);
        }
        self.skipWhitespaces();
        return true;
    }

    @SuppressWarnings("unchecked")
    private static ResolvedPropertySchema resolveObjectPropertySchema(
            JsonParser self,
            SchemaRepair schemaRepairer,
            ParserSchema.ObjectSchemaConfig schemaConfig,
            String key) {

        if (schemaRepairer == null || schemaConfig == null) {
            return new ResolvedPropertySchema(null, List.of(), false);
        }

        Map<String, Object> propSchema = null;
        List<Map<String, Object>> extraSchemas = new ArrayList<>();

        if (schemaConfig.properties().containsKey(key)) {
            Object schemaValue = schemaConfig.properties().get(key);
            if (schemaValue != null && !(schemaValue instanceof Map || schemaValue instanceof Boolean)) {
                throw new IllegalArgumentException("Schema must be an object.");
            }
            if (schemaValue instanceof Map) {
                propSchema = (Map<String, Object>) schemaValue;
            }
            return new ResolvedPropertySchema(propSchema, extraSchemas, false);
        }

        if (schemaConfig.patternProperties() != null && !schemaConfig.patternProperties().isEmpty()) {
            PatternProperties.MatchResult result = PatternProperties.matchPatternProperties(
                    schemaConfig.patternProperties(), key);
            for (String pattern : result.unsupportedPatterns()) {
                self.log("Skipped unsupported patternProperties regex '" + pattern + "' while parsing object key '" + key + "'");
            }
            if (!result.matchedSchemas().isEmpty()) {
                Object primary = result.matchedSchemas().get(0);
                if (primary != null && !(primary instanceof Map || primary instanceof Boolean)) {
                    throw new IllegalArgumentException("Schema must be an object.");
                }
                if (primary instanceof Map) {
                    propSchema = (Map<String, Object>) primary;
                }
                for (int i = 1; i < result.matchedSchemas().size(); i++) {
                    Object extra = result.matchedSchemas().get(i);
                    if (extra != null && !(extra instanceof Map || extra instanceof Boolean)) {
                        throw new IllegalArgumentException("Schema must be an object.");
                    }
                    if (extra instanceof Map) {
                        extraSchemas.add((Map<String, Object>) extra);
                    }
                }
                return new ResolvedPropertySchema(propSchema, extraSchemas, false);
            }
        }

        Object additionalProps = schemaConfig.additionalProperties();
        if (additionalProps == Boolean.FALSE) {
            return new ResolvedPropertySchema(null, extraSchemas, true);
        }
        if (additionalProps instanceof Map ap) {
            return new ResolvedPropertySchema((Map<String, Object>) ap, extraSchemas, false);
        }
        return new ResolvedPropertySchema(null, extraSchemas, false);
    }

    private static Object parseObjectValue(
            JsonParser self,
            SchemaRepair schemaRepairer,
            Map<String, Object> propSchema,
            String keyPath) {

        self.getContext().set(JsonContext.ContextValues.OBJECT_VALUE);
        try {
            self.skipWhitespaces();
            Character ch = self.getCharAt();
            if (ch != null && (ch == ',' || ch == '}')) {
                self.log("While parsing an object value we found a stray " + ch + ", ignoring it");
                if (schemaRepairer != null) {
                    return schemaRepairer.repairValue(Constants.MISSING_VALUE, propSchema, keyPath);
                }
                return "";
            }

            if (schemaRepairer != null && propSchema != null) {
                return self.parseJson(propSchema, keyPath);
            }
            return self.parseJson(null, "$");
        } finally {
            self.getContext().reset();
        }
    }

    private static EmptyObjectResult repairEmptyObjectResult(
            JsonParser self,
            Map<String, Object> obj,
            int startIndex,
            Map<String, Object> schema,
            String path,
            SchemaRepair schemaRepairer) {

        if (!obj.isEmpty() || self.getIndex() - startIndex <= 2) {
            return new EmptyObjectResult(false, null);
        }

        if (self.isStrict()) {
            self.log("Parsed object is empty but contains extra characters in strict mode, raising an error");
            throw new IllegalArgumentException("Parsed object is empty but contains extra characters in strict mode.");
        }

        String jsonStr = self.getJsonStr();
        int endIdx = Math.min(self.getIndex() + 1, jsonStr.length());
        String attemptedObject = jsonStr.substring(startIndex - 1, endIdx);
        String body = attemptedObject.substring(1);
        if (body.endsWith("}")) {
            body = body.substring(0, body.length() - 1);
        }
        body = body.stripLeading();

        if (body.isEmpty()) {
            return new EmptyObjectResult(false, null);
        }

        if ((body.startsWith("\\\"") && body.contains("\\\":")) ||
                (body.startsWith("\\'") && body.contains("\\':"))) {
            String normalizedObject = attemptedObject.replace("\\\"", "\"").replace("\\'", "'");
            self.log("Parsed object is empty but the input starts like an escaped object key, normalizing and reparsing it as an object");
            jsonStr = jsonStr.substring(0, startIndex - 1) + normalizedObject + jsonStr.substring(endIdx);
            self.setJsonStr(jsonStr);
            self.setIndex(startIndex);
            self.getContext().enter(JsonContext.ContextValues.OBJECT_KEY);
            try {
                Object repairedValue = self.parseObject(schema, path);
                return new EmptyObjectResult(true, repairedValue);
            } finally {
                self.getContext().reset();
            }
        }

        // Check if body contains an object-style separator
        Character inQuote = null;
        int backslashes = 0;
        String classifyResult = "array";
        for (int i = 0; i < body.length(); i++) {
            char c = body.charAt(i);
            if (c == '\\') {
                backslashes++;
                continue;
            }
            if (inQuote != null) {
                if (c == inQuote && backslashes % 2 == 0) {
                    inQuote = null;
                }
            } else if (Constants.STRING_DELIMITERS.contains(c) && backslashes % 2 == 0) {
                inQuote = c;
            } else if (c == ':' && backslashes % 2 == 0) {
                self.log("Parsed object is empty but the input still contains an object-style separator, keeping object repair");
                classifyResult = "keep";
                break;
            }
            backslashes = 0;
        }

        if ("keep".equals(classifyResult)) {
            return new EmptyObjectResult(false, null);
        }

        // Check for salvage mode
        if (schemaRepairer != null && "salvage".equals(schemaRepairer.getSchemaRepairMode()) &&
                schema instanceof Map && !schemaRepairer.isArraySchema(schema) &&
                schemaRepairer.isObjectSchema(schema)) {
            self.log("Parsed object is empty but salvage schema expects an object, reparsing set-like members as null-valued object keys");
            self.setIndex(startIndex);
            self.getContext().enter(JsonContext.ContextValues.OBJECT_KEY);
            Object setItems;
            try {
                setItems = self.parseArray(null, "$", ']');
            } finally {
                self.getContext().reset();
            }
            if (setItems instanceof List<?> list) {
                List<String> keyCandidates = new ArrayList<>();
                for (Object item : list) {
                    if (item instanceof String s && !s.isEmpty()) {
                        keyCandidates.add(s);
                    }
                }
                if (keyCandidates.size() == list.size()) {
                    Map<String, Object> result = new LinkedHashMap<>();
                    for (String k : keyCandidates) {
                        result.put(k, null);
                    }
                    return new EmptyObjectResult(true, result);
                }
            }
            return new EmptyObjectResult(true, setItems);
        }

        // Parse as array
        self.log("Parsed object is empty, we will try to parse this as an array instead");
        self.setIndex(startIndex);
        self.getContext().enter(JsonContext.ContextValues.OBJECT_KEY);
        Object repairedArray;
        try {
            repairedArray = self.parseArray(null, "$", ']');
        } finally {
            self.getContext().reset();
        }
        return new EmptyObjectResult(true, repairedArray);
    }

    private static Object completeObjectParse(
            JsonParser self,
            Map<String, Object> obj,
            Map<String, Object> schema,
            String path,
            SchemaRepair schemaRepairer,
            ParserSchema.ObjectSchemaConfig schemaConfig) {

        if (self.getContext().isEmpty()) {
            Character ch = self.getCharAt();
            if (ch != null && ch == '}' && self.getContext().getCurrent() != JsonContext.ContextValues.OBJECT_KEY &&
                    self.getContext().getCurrent() != JsonContext.ContextValues.OBJECT_VALUE) {
                if (self.isStrict()) {
                    self.log("Found an extra closing brace in strict mode while parsing object, raising an error");
                    throw new IllegalArgumentException("Found an extra closing brace in strict mode while parsing object.");
                }
                self.log("Found an extra closing brace that shouldn't be there, skipping it");
                self.setIndex(self.getIndex() + 1);
            }
            return obj;
        }

        self.skipWhitespaces();
        Character ch = self.getCharAt();
        if (ch != null && ch == ',') {
            self.setIndex(self.getIndex() + 1);
            self.skipWhitespaces();
            ch = self.getCharAt();
            if (ch != null && Constants.STRING_DELIMITERS.contains(ch) && !self.isStrict()) {
                self.log("Found a comma and string delimiter after object closing brace, checking for additional key-value pairs");
                Object additionalObj = self.parseObject(schema, path);
                if (additionalObj instanceof Map<?, ?> additionalMap) {
                    obj.putAll((Map<String, Object>) additionalMap);
                }
            }
        }

        return finalizeObject(obj, schemaRepairer, schemaConfig, path);
    }

    private static Object finalizeObject(
            Map<String, Object> obj,
            SchemaRepair schemaRepairer,
            ParserSchema.ObjectSchemaConfig schemaConfig,
            String path) {

        if (schemaRepairer == null || schemaConfig == null) {
            return obj;
        }

        List<String> missingRequired = new ArrayList<>();
        for (String key : schemaConfig.required()) {
            if (!obj.containsKey(key)) {
                missingRequired.add(key);
            }
        }
        if (!missingRequired.isEmpty() && !"salvage".equals(schemaRepairer.getSchemaRepairMode())) {
            throw new IllegalArgumentException(
                    "Missing required properties at " + path + ": " + String.join(", ", missingRequired));
        }

        for (Map.Entry<String, Object> propEntry : schemaConfig.properties().entrySet()) {
            String key = propEntry.getKey();
            if (obj.containsKey(key) || schemaConfig.required().contains(key)) continue;
            Object propSchema = propEntry.getValue();
            if (propSchema instanceof Map propMap && propMap.containsKey("default")) {
                obj.put(key, schemaRepairer.copyJsonValue(propMap.get("default"), path + "." + key, "default"));
                schemaRepairer.log("Inserted default value for missing property", path + "." + key);
            }
        }

        return obj;
    }

    private record ParseObjectKeyResult(String key, int rollbackIndex) {}
    private record ResolvedPropertySchema(
            Map<String, Object> propSchema,
            List<Map<String, Object>> extraSchemas,
            boolean dropProperty) {}
    private record EmptyObjectResult(boolean repaired, Object value) {}
}
