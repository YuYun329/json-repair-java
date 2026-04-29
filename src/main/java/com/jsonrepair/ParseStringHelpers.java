package com.jsonrepair;

import com.jsonrepair.utils.Constants;
import java.util.ArrayList;
import java.util.List;

/**
 * Helpers used by string parsing.
 * Mirrors parse_string_helpers/ in the Python json_repair.
 */
public final class ParseStringHelpers {

    private ParseStringHelpers() {}

    /**
     * Classify a comma found in object value context.
     * Returns "member" if the comma starts a new object member,
     * "container" if it opens an inline container,
     * "string" if it's part of the current string value.
     */
    public static String classifyObjectValueComma(JsonParser self) {
        int nextIdx = self.scrollWhitespaces(1);
        Character nextC = self.getCharAt(nextIdx);
        if (nextC == null || nextC == '}') {
            return "member";
        }

        if (Constants.STRING_DELIMITERS.contains(nextC)) {
            int keyEndIdx = self.skipToCharacter(nextC, nextIdx + 1);
            if (self.getCharAt(keyEndIdx) == null) {
                return "string";
            }
            keyEndIdx = self.scrollWhitespaces(keyEndIdx + 1);
            Character afterKey = self.getCharAt(keyEndIdx);
            return afterKey != null && afterKey == ':' ? "member" : "string";
        }

        if (nextC == '`') {
            int bareKeyIdx = nextIdx + 1;
            while (true) {
                Character keyChar = self.getCharAt(bareKeyIdx);
                if (keyChar == null || !(Character.isLetterOrDigit(keyChar) || keyChar == '_' || keyChar == '-')) {
                    break;
                }
                bareKeyIdx++;
            }
            bareKeyIdx = self.scrollWhitespaces(bareKeyIdx);
            Character afterKey = self.getCharAt(bareKeyIdx);
            return afterKey != null && afterKey == ':' ? "member" : "string";
        }

        if (nextC != null && (Character.isLetterOrDigit(nextC) || nextC == '_')) {
            int bareKeyIdx = nextIdx;
            while (true) {
                Character keyChar = self.getCharAt(bareKeyIdx);
                if (keyChar == null || !(Character.isLetterOrDigit(keyChar) || keyChar == '_' || keyChar == '-')) {
                    break;
                }
                bareKeyIdx++;
            }
            bareKeyIdx = self.scrollWhitespaces(bareKeyIdx);
            Character afterKey = self.getCharAt(bareKeyIdx);
            if (afterKey != null && afterKey == ':') {
                return "member";
            }
        }

        int nextQuoteIdx = self.skipToCharacter(new char[] {'"', '\'', '“', '”'}, nextIdx);
        Character nextQuote = self.getCharAt(nextQuoteIdx);
        if (nextQuote == null) {
            return "string";
        }

        int containerIdx = self.skipToCharacter(new char[] {'{', '['}, nextIdx);
        Character containerC = self.getCharAt(containerIdx);
        if ((containerC != null && (containerC == '{' || containerC == '[')) && containerIdx < nextQuoteIdx) {
            return "container";
        }

        int keyEndIdx = self.skipToCharacter(nextQuote, nextQuoteIdx + 1);
        if (self.getCharAt(keyEndIdx) == null) {
            return "string";
        }
        keyEndIdx = self.scrollWhitespaces(keyEndIdx + 1);
        Character afterKey = self.getCharAt(keyEndIdx);
        return afterKey != null && afterKey == ':' ? "member" : "string";
    }

    /**
     * Update the inline container stack during string parsing.
     * Returns [pendingInlineContainer, keepInlineContainerChar].
     */
    public static boolean[] updateInlineContainerStack(
            char ch,
            boolean pendingInlineContainer,
            List<Character> inlineContainerStack) {
        if (ch == '{' || ch == '[') {
            if (pendingInlineContainer) {
                inlineContainerStack.add(ch);
                return new boolean[] {false, false};
            }
            if (!inlineContainerStack.isEmpty()) {
                inlineContainerStack.add(ch);
            }
        }

        if (!inlineContainerStack.isEmpty()) {
            char top = inlineContainerStack.get(inlineContainerStack.size() - 1);
            if ((ch == '}' && top == '{') || (ch == ']' && top == '[')) {
                inlineContainerStack.remove(inlineContainerStack.size() - 1);
                return new boolean[] {pendingInlineContainer, true};
            }
        }

        return new boolean[] {pendingInlineContainer, false};
    }

    /**
     * Parse boolean or null literal from the current position.
     */
    public static Object parseBooleanOrNull(JsonParser self) {
        Character ch = self.getCharAt();
        if (ch == null) return "";

        char lowerCh = Character.toLowerCase(ch);
        String valueStr;
        Object result;
        switch (lowerCh) {
            case 't' -> { valueStr = "true";  result = Boolean.TRUE; }
            case 'f' -> { valueStr = "false"; result = Boolean.FALSE; }
            case 'n' -> { valueStr = "null";  result = null; }
            default -> { return ""; }
        }

        int i = 0;
        int startingIndex = self.getIndex();
        while (ch != null && i < valueStr.length() && Character.toLowerCase(ch) == valueStr.charAt(i)) {
            i++;
            self.setIndex(self.getIndex() + 1);
            ch = self.getCharAt();
            if (ch != null) lowerCh = Character.toLowerCase(ch);
        }
        if (i == valueStr.length()) {
            return result;
        }

        self.setIndex(startingIndex);
        return "";
    }

    /**
     * Parse a JSON block enclosed in ```json ... ``` fences.
     * Returns the parsed value, or null if no such block is found.
     */
    public static Object parseJsonLlmBlock(JsonParser self) {
        String jsonStr = self.getJsonStr();
        int idx = self.getIndex();
        if (idx + 7 <= jsonStr.length() && jsonStr.substring(idx, idx + 7).equals("```json")) {
            int i = self.skipToCharacter('`', 7);
            if (i > 0 && idx + i + 3 <= jsonStr.length() && jsonStr.substring(idx + i, idx + i + 3).equals("```")) {
                self.setIndex(idx + 7);
                return self.parseJson(null, "$");
            }
        }
        return null;
    }
}
