package com.jsonrepair;

import com.jsonrepair.utils.Constants;
import com.jsonrepair.utils.JsonContext;
import com.jsonrepair.utils.ObjectComparer;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Parse JSON arrays.
 * Mirrors parse_array.py in the Python json_repair.
 */
public final class ParseArray {

    private ParseArray() {}

    /**
     * Parse a JSON array [val1, val2, ...].
     */
    public static List<Object> parseArray(
            JsonParser self,
            Map<String, Object> schema,
            String path,
            char closingDelimiter) {

        ParserSchema.ResolvedArraySchema resolved = ParserSchema.resolveParserArraySchema(
                self.getSchemaRepairer(), schema);
        SchemaRepair schemaRepairer = resolved.repairer();
        Map<String, Object> resolvedSchema = resolved.schema();
        ParserSchema.ArraySchemaConfig schemaConfig = resolved.config();

        boolean salvageMode = schemaRepairer != null &&
                "salvage".equals(schemaRepairer.getSchemaRepairMode());

        List<Object> arr = new ArrayList<>();
        self.getContext().enter(JsonContext.ContextValues.ARRAY);
        try {
            self.skipWhitespaces();
            Character ch = self.getCharAt();
            int idx = 0;
            while (ch != null && ch != closingDelimiter && ch != '}') {
                ResolvedItemSchema itemResult = resolveArrayItemSchema(schemaConfig, idx);
                Map<String, Object> itemSchema = itemResult.schema();
                boolean dropItem = itemResult.dropItem();

                String itemPath = path + "[" + idx + "]";
                SchemaRepair activeSchemaRepairer;
                if (schemaRepairer != null && !dropItem && !salvageMode) {
                    activeSchemaRepairer = schemaRepairer;
                } else {
                    activeSchemaRepairer = null;
                }

                Object value;
                if (ch != null && Constants.STRING_DELIMITERS.contains(ch)) {
                    int i = 1;
                    i = self.skipToCharacter(ch, i);
                    i = self.scrollWhitespaces(i + 1);
                    Character afterChar = self.getCharAt(i);
                    if (afterChar != null && afterChar == ':') {
                        if (activeSchemaRepairer != null && itemSchema != null) {
                            value = self.parseObject(itemSchema, itemPath);
                            value = activeSchemaRepairer.repairValue(value, itemSchema, itemPath);
                        } else {
                            value = self.parseObject(null, null);
                        }
                    } else {
                        value = self.parseString();
                        if (activeSchemaRepairer != null && itemSchema != null) {
                            value = activeSchemaRepairer.repairValue(value, itemSchema, itemPath);
                        }
                    }
                } else {
                    if (activeSchemaRepairer != null && itemSchema != null) {
                        value = self.parseJson(itemSchema, itemPath);
                    } else {
                        value = self.parseJson(null, "$");
                    }
                }

                if (ObjectComparer.isStrictlyEmpty(value) &&
                        self.getCharAt() != null && self.getCharAt() != closingDelimiter && self.getCharAt() != ',') {
                    self.setIndex(self.getIndex() + 1);
                } else if (isEllipsis(value)) {
                    self.log("While parsing an array, found a stray '...'; ignoring it");
                } else if (!dropItem) {
                    arr.add(value);
                } else if (schemaRepairer != null) {
                    schemaRepairer.log("Dropped extra array item not covered by schema", itemPath);
                }

                idx++;
                ch = self.getCharAt();
                while (ch != null && ch != closingDelimiter && (Character.isWhitespace(ch) || ch == ',')) {
                    if (ch == ',' && self.isStrict()) {
                        int peekIdx = self.getIndex() + 1;
                        while (peekIdx < self.getJsonStr().length() && Character.isWhitespace(self.getJsonStr().charAt(peekIdx))) {
                            peekIdx++;
                        }
                        if (peekIdx < self.getJsonStr().length() && self.getJsonStr().charAt(peekIdx) == closingDelimiter) {
                            self.log("Trailing comma found in strict mode while parsing array, raising an error");
                            throw new IllegalArgumentException("Trailing comma found in strict mode while parsing array.");
                        }
                    }
                    self.setIndex(self.getIndex() + 1);
                    ch = self.getCharAt();
                }
            }

            if (ch != null && ch != closingDelimiter) {
                self.log("While parsing an array we missed the closing " + closingDelimiter + ", ignoring it");
            }

            self.setIndex(self.getIndex() + 1);
            return arr;
        } finally {
            self.getContext().reset();
        }
    }

    private static boolean isEllipsis(Object value) {
        return "...".equals(value);
    }

    @SuppressWarnings("unchecked")
    static ResolvedItemSchema resolveArrayItemSchema(
            ParserSchema.ArraySchemaConfig config, int idx) {
        if (config == null) {
            return new ResolvedItemSchema(null, false);
        }

        Map<String, Object> itemSchema = null;
        boolean dropItem = false;

        if (config.itemsSchema() instanceof List<?> itemsList) {
            if (idx < itemsList.size()) {
                Object raw = itemsList.get(idx);
                if (raw != null && !(raw instanceof Map || raw instanceof Boolean)) {
                    throw new IllegalArgumentException("Schema must be an object.");
                }
                if (raw instanceof Map) {
                    itemSchema = (Map<String, Object>) raw;
                }
            } else if (config.additionalItems() == Boolean.FALSE) {
                dropItem = true;
            } else if (config.additionalItems() instanceof Map) {
                itemSchema = (Map<String, Object>) config.additionalItems();
            }
        } else if (config.itemsSchema() instanceof Map) {
            itemSchema = (Map<String, Object>) config.itemsSchema();
        }

        return new ResolvedItemSchema(itemSchema, dropItem);
    }

    record ResolvedItemSchema(Map<String, Object> schema, boolean dropItem) {}
}
