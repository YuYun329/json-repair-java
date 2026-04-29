package com.jsonrepair;

import com.jsonrepair.utils.JsonContext;
import com.jsonrepair.utils.ObjectComparer;
import java.util.AbstractMap;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Core JSON parser with repair heuristics.
 * Mirrors json_parser.py in the Python json_repair.
 *
 * Splits parse methods across separate classes (ParseArray, ParseObject, etc.)
 * but calls them through instance-level delegation for a clean API.
 */
public class JsonParser {

    // --- State fields (package-private for access by parse helper classes) ---

    /** The JSON string to parse. */
    String jsonStr;

    /** Current parsing position. */
    int index = 0;

    /** Parsing context stack (object key, object value, array). */
    final JsonContext context = new JsonContext();

    /** Deferred contexts to re-enter when parse_json is called again. */
    final List<JsonContext.ContextValues> deferredContexts = new ArrayList<>();

    /** Whether logging is enabled. */
    boolean logging;

    /** Accumulated repair log entries. */
    final List<Map<String, String>> logger = new ArrayList<>();

    /** When true, keep repair results stable for streaming JSON. */
    final boolean streamStable;

    /** When true, surface structural problems as errors instead of repairing. */
    final boolean strict;

    /** Schema repairer for schema-guided parsing (optional). */
    SchemaRepair schemaRepairer;

    // ==================== Constructor ====================

    public JsonParser(
            String jsonStr,
            boolean logging,
            boolean streamStable,
            boolean strict) {
        this.jsonStr = jsonStr;
        this.logging = logging;
        this.streamStable = streamStable;
        this.strict = strict;
    }

    // ==================== Public API ====================

    public Object parse() {
        return parseTopLevel(this::parseJsonTop);
    }

    public Object parseWithSchema(SchemaRepair repairer, Map<String, Object> schema) {
        this.schemaRepairer = repairer;
        return parseTopLevel(() -> parseJson(schema, "$"));
    }

    // ==================== Top-level parsing ====================

    Object parseTopLevel(java.util.function.Supplier<Object> parseElement) {
        Object json = parseElement.get();
        if (index < jsonStr.length()) {
            log("The parser returned early, checking if there's more json elements");
            List<Object> jsonList = new ArrayList<>();
            jsonList.add(json);
            while (index < jsonStr.length()) {
                context.clear();
                deferredContexts.clear();
                Object j = parseElement.get();
                if (!isEffectivelyNull(j)) {
                    if (ObjectComparer.isSameObject(jsonList.get(jsonList.size() - 1), j)) {
                        jsonList.remove(jsonList.size() - 1);
                    } else {
                        if (isEffectivelyNull(jsonList.get(jsonList.size() - 1))) {
                            jsonList.remove(jsonList.size() - 1);
                        }
                    }
                    jsonList.add(j);
                } else {
                    index++;
                }
            }
            if (jsonList.size() == 1) {
                log("There were no more elements, returning the element without the array");
                json = jsonList.get(0);
            } else if (strict) {
                log("Multiple top-level JSON elements found in strict mode, raising an error");
                throw new IllegalArgumentException("Multiple top-level JSON elements found in strict mode.");
            }
        }
        return json;
    }

    private static boolean isEffectivelyNull(Object obj) {
        if (obj == null) return true;
        if (obj instanceof String s) return s.isEmpty();
        return false;
    }

    // ==================== Main parse dispatch ====================

    public Object parseJson(Map<String, Object> schema, String path) {
        // Handle deferred contexts
        if (!deferredContexts.isEmpty()) {
            List<JsonContext.ContextValues> saved = new ArrayList<>(deferredContexts);
            deferredContexts.clear();
            for (JsonContext.ContextValues cv : saved) {
                context.enter(cv);
            }
            try {
                return parseJson(schema, path);
            } finally {
                for (int i = 0; i < saved.size(); i++) {
                    context.reset();
                }
            }
        }

        Map.Entry<SchemaRepair, Map<String, Object>> resolved = resolveSchemaForParse(schema);
        SchemaRepair repairer = resolved.getKey();
        Map<String, Object> resolvedSchema = resolved.getValue();

        return parseJsonInternal(repairer, resolvedSchema, path);
    }

    private Object parseJsonInternal(SchemaRepair repairer, Map<String, Object> schema, String path) {
        while (true) {
            Character ch = getCharAt();
            if (ch == null) return "";

            // Object
            if (ch == '{') {
                index++;
                Object value;
                if (repairer != null && schema != null) {
                    value = ParseObject.parseObject(this, schema, path);
                } else {
                    value = ParseObject.parseObject(this, null, null);
                }
                return finalizeParsedValue(value, repairer, schema, path);
            }

            // Array
            if (ch == '[') {
                index++;
                Object value;
                if (repairer != null && schema != null) {
                    value = ParseArray.parseArray(this, schema, path, ']');
                } else {
                    value = ParseArray.parseArray(this, null, null, ']');
                }
                return finalizeParsedValue(value, repairer, schema, path);
            }

            // Parenthesized
            if (ch == '(') {
                if (!context.isEmpty() || ParserParenthesized.topLevelParenthesizedCanStartValue(this)) {
                    Object value;
                    if (repairer != null && schema != null) {
                        value = parseParenthesized(schema, path);
                    } else {
                        value = parseParenthesized(null, null);
                    }
                    return finalizeParsedValue(value, repairer, schema, path);
                }
                index++;
                continue;
            }

            // String
            if (!context.isEmpty() && (isStringDelimiter(ch) || Character.isLetter(ch))) {
                Object value = parseString();
                return finalizeParsedValue(value, repairer, schema, path);
            }

            // Number
            if (!context.isEmpty() && (Character.isDigit(ch) || ch == '-' || ch == '.')) {
                Object value = parseNumber();
                return finalizeParsedValue(value, repairer, schema, path);
            }

            // Comment
            if (ch == '#' || ch == '/') {
                Object value = parseComment();
                return finalizeParsedValue(value, repairer, schema, path);
            }

            // Skip unknown
            index++;
        }
    }

    public Object parseJson() {
        return parseJson(null, "$");
    }

    // ==================== Schema resolution for parse ====================

    @SuppressWarnings("unchecked")
    private Map.Entry<SchemaRepair, Map<String, Object>> resolveSchemaForParse(Map<String, Object> schema) {
        SchemaRepair repairer = null;
        Map<String, Object> resolvedSchema = schema;

        if (this.schemaRepairer != null && schema != null) {
            Object resolved = this.schemaRepairer.resolveSchema(schema);
            if (resolved == Boolean.TRUE) {
                return new AbstractMap.SimpleEntry<>(null, null);
            }
            if (resolved == Boolean.FALSE) {
                throw new IllegalArgumentException("Schema does not allow any values.");
            }
            if (resolved instanceof Map) {
                repairer = this.schemaRepairer;
                resolvedSchema = (Map<String, Object>) resolved;
            }
        }

        return new AbstractMap.SimpleEntry<>(repairer, resolvedSchema);
    }

    private static Object finalizeParsedValue(
            Object value, SchemaRepair repairer, Map<String, Object> schema, String path) {
        if (repairer == null || schema == null) return value;
        return repairer.repairValue(value, schema, path);
    }

    // ==================== Character access ====================

    public Character getCharAt(int offset) {
        int pos = index + offset;
        if (pos >= 0 && pos < jsonStr.length()) {
            return jsonStr.charAt(pos);
        }
        return null;
    }

    public Character getCharAt() {
        return getCharAt(0);
    }

    // ==================== Whitespace handling ====================

    public void skipWhitespaces() {
        int n = jsonStr.length();
        while (index < n && Character.isWhitespace(jsonStr.charAt(index))) {
            index++;
        }
    }

    public int scrollWhitespaces() {
        return scrollWhitespaces(0);
    }

    public int scrollWhitespaces(int idx) {
        int n = jsonStr.length();
        int pos = index + idx;
        while (pos < n && Character.isWhitespace(jsonStr.charAt(pos))) {
            idx++;
            pos = index + idx;
        }
        return idx;
    }

    public int skipToCharacter(char character) {
        return skipToCharacter(character, 0);
    }

    public int skipToCharacter(char character, int idx) {
        int i = index + idx;
        int n = jsonStr.length();
        int backslashes = 0;

        while (i < n) {
            char ch = jsonStr.charAt(i);

            if (ch == '\\') {
                backslashes++;
                i++;
                continue;
            }

            if (ch == character && (backslashes % 2 == 0)) {
                return i - index;
            }

            backslashes = 0;
            i++;
        }

        return n - index;
    }

    public int skipToCharacter(char[] characters) {
        return skipToCharacter(characters, 0);
    }

    public int skipToCharacter(char[] characters, int idx) {
        int i = index + idx;
        int n = jsonStr.length();
        int backslashes = 0;

        while (i < n) {
            char ch = jsonStr.charAt(i);

            if (ch == '\\') {
                backslashes++;
                i++;
                continue;
            }

            for (char target : characters) {
                if (ch == target && (backslashes % 2 == 0)) {
                    return i - index;
                }
            }

            backslashes = 0;
            i++;
        }

        return n - index;
    }

    // ==================== Method delegation to parse helper classes ====================

    public Object parseArray(Map<String, Object> schema, String path, char closingDelimiter) {
        return ParseArray.parseArray(this, schema, path, closingDelimiter);
    }

    public Object parseObject(Map<String, Object> schema, String path) {
        return ParseObject.parseObject(this, schema, path);
    }

    public Object parseString() {
        return ParseString.parseString(this);
    }

    public Object parseNumber() {
        return ParseNumber.parseNumber(this);
    }

    public Object parseComment() {
        return ParseComment.parseComment(this);
    }

    public Object parseParenthesized(Map<String, Object> schema, String path) {
        boolean explicitTuple = ParserParenthesized.parenthesizedIsExplicitTuple(this);
        index++;
        Object values = ParseArray.parseArray(this, schema, path, ')');
        if (explicitTuple || (values instanceof List && ((List<?>) values).size() != 1)) {
            return values;
        }
        if (values instanceof List && ((List<?>) values).size() == 1) {
            return ((List<?>) values).get(0);
        }
        return values;
    }

    // ==================== Logging ====================

    public void log(String text) {
        if (!logging) return;
        int window = 10;
        int start = Math.max(index - window, 0);
        int end = Math.min(index + window, jsonStr.length());
        String contextStr = jsonStr.substring(start, end);
        Map<String, String> entry = new java.util.LinkedHashMap<>();
        entry.put("text", text);
        entry.put("context", contextStr);
        logger.add(entry);
    }

    // ==================== Getters/Setters for helper classes ====================

    public String getJsonStr() { return jsonStr; }
    public void setJsonStr(String jsonStr) { this.jsonStr = jsonStr; }
    public int getIndex() { return index; }
    public void setIndex(int index) { this.index = index; }
    public JsonContext getContext() { return context; }
    public boolean isStreamStable() { return streamStable; }
    public boolean isStrict() { return strict; }
    public SchemaRepair getSchemaRepairer() { return schemaRepairer; }
    public List<Map<String, String>> getLogger() { return logger; }

    // ==================== parseJsonTop (no-arg wrapper) ====================

    private Object parseJsonTop() {
        return parseJson(null, "$");
    }

    private static boolean isStringDelimiter(char ch) {
        return ch == '"' || ch == '\'' || ch == '“' || ch == '”';
    }
}
