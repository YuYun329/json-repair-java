package com.jsonrepair;

import com.jsonrepair.utils.Constants;
import com.jsonrepair.utils.JsonContext;
import java.util.ArrayList;
import java.util.List;

/**
 * Parse JSON strings, handling all edge cases and malformed input.
 * Mirrors parse_string.py in the Python json_repair.
 */
public final class ParseString {

    private static final Object NO_DIRECT_RESULT = new Object() {
        @Override public String toString() { return "<NO_DIRECT_RESULT>"; }
    };

    private static final java.util.Map<Character, Character> INLINE_CONTAINER_CLOSING = java.util.Map.of(
            '[', ']', '{', '}', '(', ')');

    private ParseString() {}

    /**
     * Main entry point: parse a JSON string value.
     */
    public static Object parseString(JsonParser self) {
        Object[] result = prepareStringEntry(self);
        StringParseState state = (StringParseState) result[0];
        Object directResult = result[1];

        if (directResult != NO_DIRECT_RESULT) {
            return directResult;
        }

        Character ch = scanStringBody(self, state);
        return finalizeStringResult(self, state, ch);
    }

    // ==================== StringParseState ====================

    static class StringParseState {
        boolean missingQuotes = false;
        boolean doubledQuotes = false;
        char lstringDelimiter = '"';
        char rstringDelimiter = '"';
        StringBuilder stringAcc = new StringBuilder();
        boolean unmatchedDelimiter = false;
        boolean pendingInlineContainer = false;
        List<Character> inlineContainerStack = new ArrayList<>();
    }

    // ==================== _try_parse_simple_quoted_string ====================

    private static String tryParseSimpleQuotedString(JsonParser self) {
        Character ch = self.getCharAt();
        if (ch == null || ch != '"') return null;

        int start = self.getIndex() + 1;
        String jsonStr = self.getJsonStr();
        int end = jsonStr.indexOf('"', start);
        if (end == -1) return null;

        String value = jsonStr.substring(start, end);
        if (value.contains("\\") || value.contains("\n") || value.contains("\r")) {
            return null;
        }

        int nextIndex = end + 1;
        int limit = jsonStr.length();
        while (nextIndex < limit && Character.isWhitespace(jsonStr.charAt(nextIndex))) {
            nextIndex++;
        }
        Character nextChar = nextIndex < limit ? jsonStr.charAt(nextIndex) : null;

        JsonContext.ContextValues currentContext = self.getContext().getCurrent();
        if (currentContext == JsonContext.ContextValues.OBJECT_KEY) {
            if (nextChar == null || nextChar != ':') return null;
        } else if (currentContext == JsonContext.ContextValues.OBJECT_VALUE) {
            if (nextChar != null && nextChar != ',' && nextChar != '}') return null;
        } else if (currentContext == JsonContext.ContextValues.ARRAY) {
            if (nextChar != null && nextChar != ',' && nextChar != ']') return null;
        } else if (nextChar != null) {
            return null;
        }

        self.setIndex(end + 1);
        return value;
    }

    // ==================== _append_literal_char ====================

    private static Character appendLiteralChar(JsonParser self, StringParseState state, char currentChar) {
        state.stringAcc.append(currentChar);
        self.setIndex(self.getIndex() + 1);
        return self.getCharAt();
    }

    // ==================== _prepare_string_entry ====================

    private static Object[] prepareStringEntry(JsonParser self) {
        Character ch = self.getCharAt();
        if (ch != null && (ch == '#' || ch == '/')) {
            return new Object[] {null, self.parseComment()};
        }

        while (ch != null && !Constants.STRING_DELIMITERS.contains(ch) && !Character.isLetterOrDigit(ch)
                && ch != '_' && ch != '@' && ch != '$') {
            self.setIndex(self.getIndex() + 1);
            ch = self.getCharAt();
        }

        if (ch == null) {
            return new Object[] {null, ""};
        }

        String fastPathValue = tryParseSimpleQuotedString(self);
        if (fastPathValue != null) {
            return new Object[] {null, fastPathValue};
        }

        StringParseState state = new StringParseState();

        if (ch == '\'') {
            if (self.isStrict()) {
                throw new IllegalArgumentException("Found single quotes in strict mode.");
            }
            state.lstringDelimiter = '\'';
            state.rstringDelimiter = '\'';
        } else if (ch == '“') {
            state.lstringDelimiter = '“';
            state.rstringDelimiter = '”';
        } else {
            if (Character.isLetterOrDigit(ch)) {
                char lowerCh = Character.toLowerCase(ch);
                if ((lowerCh == 't' || lowerCh == 'f' || lowerCh == 'n') &&
                        self.getContext().getCurrent() != JsonContext.ContextValues.OBJECT_KEY) {
                    Object value = ParseStringHelpers.parseBooleanOrNull(self);
                    if (!"".equals(value)) {
                        return new Object[] {state, value};
                    }
                }
            }
            self.log("While parsing a string, we found a literal instead of a quote");
            state.missingQuotes = true;
            if (self.isStrict()) {
                throw new IllegalArgumentException("Found unquoted string in strict mode.");
            }
        }

        if (!state.missingQuotes) {
            self.setIndex(self.getIndex() + 1);
        }

        Character nextCh = self.getCharAt();
        if (nextCh != null && nextCh == '`') {
            Object retVal = ParseStringHelpers.parseJsonLlmBlock(self);
            if (retVal != null) {
                return new Object[] {state, retVal};
            }
            self.log("While parsing a string, we found code fences but they did not enclose valid JSON, continuing parsing the string");
        }

        nextCh = self.getCharAt();
        if (nextCh != null && nextCh == state.lstringDelimiter) {
            Character nextNext = self.getCharAt(1);
            boolean keyColon = self.getContext().getCurrent() == JsonContext.ContextValues.OBJECT_KEY && nextNext != null && nextNext == ':';
            boolean valueCommaOrBrace = self.getContext().getCurrent() == JsonContext.ContextValues.OBJECT_VALUE && nextNext != null && (nextNext == ',' || nextNext == '}');
            boolean arrayCommaOrBracket = self.getContext().getCurrent() == JsonContext.ContextValues.ARRAY && nextNext != null && (nextNext == ',' || nextNext == ']');

            if (keyColon || valueCommaOrBrace || arrayCommaOrBracket) {
                self.setIndex(self.getIndex() + 1);
                return new Object[] {state, ""};
            }

            if (nextNext != null && nextNext == state.lstringDelimiter) {
                self.log("While parsing a string, we found a doubled quote and then a quote again, ignoring it");
                if (self.isStrict()) {
                    throw new IllegalArgumentException("Found doubled quotes followed by another quote.");
                }
                return new Object[] {state, ""};
            }

            int idx = self.skipToCharacter(state.rstringDelimiter, 1);
            Character after = self.getCharAt(idx + 1);
            if (after != null && after == state.rstringDelimiter) {
                self.log("While parsing a string, we found a valid starting doubled quote");
                state.doubledQuotes = true;
                self.setIndex(self.getIndex() + 1);
            } else {
                idx = self.scrollWhitespaces(1);
                Character nextC = self.getCharAt(idx);
                if (nextC != null && (Constants.STRING_DELIMITERS.contains(nextC) || nextC == '{' || nextC == '[')) {
                    self.log("While parsing a string, we found a doubled quote but also another quote afterwards, ignoring it");
                    if (self.isStrict()) {
                        throw new IllegalArgumentException("Found doubled quotes followed by another quote while parsing a string.");
                    }
                    self.setIndex(self.getIndex() + 1);
                    return new Object[] {state, ""};
                }
                if (nextC != null && nextC != ',' && nextC != ']' && nextC != '}') {
                    self.log("While parsing a string, we found a doubled quote but it was a mistake, removing one quote");
                    self.setIndex(self.getIndex() + 1);
                }
            }
        }

        return new Object[] {state, NO_DIRECT_RESULT};
    }

    // ==================== _normalize_escape_sequence ====================

    private static Object[] normalizeEscapeSequence(JsonParser self, StringParseState state, char ch) {
        self.log("Found a stray escape sequence, normalizing it");

        if (ch == state.rstringDelimiter || ch == 't' || ch == 'n' || ch == 'r' || ch == 'b' || ch == '\\') {
            if (state.stringAcc.length() > 0) {
                state.stringAcc.deleteCharAt(state.stringAcc.length() - 1);
            }
            char replacement = switch (ch) {
                case 't' -> '\t';
                case 'n' -> '\n';
                case 'r' -> '\r';
                case 'b' -> '\b';
                default -> ch;
            };
            state.stringAcc.append(replacement);
            self.setIndex(self.getIndex() + 1);
            Character nextChar = self.getCharAt();
            while (nextChar != null && state.stringAcc.length() > 0 &&
                    state.stringAcc.charAt(state.stringAcc.length() - 1) == '\\' &&
                    (nextChar == state.rstringDelimiter || nextChar == '\\')) {
                state.stringAcc.deleteCharAt(state.stringAcc.length() - 1);
                state.stringAcc.append(nextChar);
                self.setIndex(self.getIndex() + 1);
                nextChar = self.getCharAt();
            }
            return new Object[] {Boolean.TRUE, nextChar};
        }

        if (ch == 'u' || ch == 'x') {
            int numChars = ch == 'u' ? 4 : 2;
            if (self.getIndex() + 1 + numChars <= self.getJsonStr().length()) {
                String hex = self.getJsonStr().substring(self.getIndex() + 1, self.getIndex() + 1 + numChars);
                if (hex.length() == numChars && hex.matches("[0-9a-fA-F]+")) {
                    self.log("Found a unicode escape sequence, normalizing it");
                    if (state.stringAcc.length() > 0) {
                        state.stringAcc.deleteCharAt(state.stringAcc.length() - 1);
                    }
                    state.stringAcc.append((char) Integer.parseInt(hex, 16));
                    self.setIndex(self.getIndex() + 1 + numChars);
                    return new Object[] {Boolean.TRUE, self.getCharAt()};
                }
            }
        } else if (Constants.STRING_DELIMITERS.contains(ch) && ch != state.rstringDelimiter) {
            self.log("Found a delimiter that was escaped but shouldn't be escaped, removing the escape");
            if (state.stringAcc.length() > 0) {
                state.stringAcc.deleteCharAt(state.stringAcc.length() - 1);
            }
            state.stringAcc.append(ch);
            self.setIndex(self.getIndex() + 1);
            return new Object[] {Boolean.TRUE, self.getCharAt()};
        }

        return new Object[] {Boolean.FALSE, ch};
    }

    // ==================== Brace/Code Fence Helpers ====================

    private static boolean braceBeforeCodeFenceBelongsToString(JsonParser self, StringParseState state, int fenceIdx) {
        int quoteSearchIdx = fenceIdx + 3;
        int nextContentIdx = scrollCommentPrefixedMemberStart(self, quoteSearchIdx);
        boolean keepPostFenceContainer = false;

        Character containerOpener = self.getCharAt(nextContentIdx);
        if (containerOpener != null && INLINE_CONTAINER_CLOSING.containsKey(containerOpener)) {
            Integer containerEndIdx = skipInlineContainer(self, nextContentIdx);
            if (containerEndIdx != null) {
                if (postFenceContainerStartsNextMember(self, containerEndIdx)) {
                    return false;
                }
                keepPostFenceContainer = true;
                quoteSearchIdx = containerEndIdx;
            }
        }

        int quoteIdx = self.skipToCharacter(state.rstringDelimiter, quoteSearchIdx);
        while (self.getCharAt(quoteIdx) != null && self.getCharAt(quoteIdx) == state.rstringDelimiter) {
            int afterQuoteIdx = self.scrollWhitespaces(quoteIdx + 1);
            Character afterQuote = self.getCharAt(afterQuoteIdx);
            if (afterQuote == null || afterQuote == ',' || afterQuote == '}' || afterQuote == ']') {
                if (keepPostFenceContainer) {
                    state.pendingInlineContainer = true;
                }
                return true;
            }
            quoteIdx = self.skipToCharacter(state.rstringDelimiter, quoteIdx + 1);
        }
        return false;
    }

    private static boolean bareKeyIsFollowedByColon(JsonParser self, int keyIdx) {
        Character keyChar = self.getCharAt(keyIdx);
        if (keyChar == null || !(Character.isLetterOrDigit(keyChar) || keyChar == '_')) {
            return false;
        }

        while (true) {
            keyChar = self.getCharAt(keyIdx);
            if (keyChar == null || !(Character.isLetterOrDigit(keyChar) || keyChar == '_' || keyChar == '-')) {
                break;
            }
            keyIdx++;
        }

        keyIdx = self.scrollWhitespaces(keyIdx);
        Character after = self.getCharAt(keyIdx);
        return after != null && after == ':';
    }

    private static boolean postFenceContainerStartsNextMember(JsonParser self, int containerEndIdx) {
        int afterContainerIdx = self.scrollWhitespaces(containerEndIdx);
        Character afterContainer = self.getCharAt(afterContainerIdx);
        if (afterContainer == null || afterContainer == '}') {
            return true;
        }
        if (afterContainer != ',') {
            return false;
        }

        int nextMemberIdx = scrollCommentPrefixedMemberStart(self, afterContainerIdx + 1);
        Character nextMember = self.getCharAt(nextMemberIdx);
        return nextMember == null || nextMember == '}' || objectMemberStartsAt(self, nextMemberIdx);
    }

    private static boolean startsNestedInlineContainer(JsonParser self, int idx) {
        Character openingDelimiter = self.getCharAt(idx);
        if (openingDelimiter == null) return false;

        int prevIdx = idx - 1;
        while (prevIdx >= 0) {
            Character prevChar = self.getCharAt(prevIdx);
            if (prevChar == null) return true;
            if (!Character.isWhitespace(prevChar)) {
                if (INLINE_CONTAINER_CLOSING.containsKey(prevChar)) return true;
                if (prevChar != ',' && prevChar != ':') return false;

                int nextIdx = self.scrollWhitespaces(idx + 1);
                Character nextChar = self.getCharAt(nextIdx);

                if (openingDelimiter == '[' || openingDelimiter == '(') {
                    if (nextChar == null) return false;
                    if (nextChar == ']' || nextChar == ')') return true;
                    if (Constants.STRING_DELIMITERS.contains(nextChar)) return true;
                    if (nextChar == '-') return true;
                    if (INLINE_CONTAINER_CLOSING.containsKey(nextChar)) return true;
                    if (nextChar == 't' || nextChar == 'f' || nextChar == 'n') return true;
                    return Character.isDigit(nextChar);
                }
                if (openingDelimiter != '{') return false;
                if (nextChar == null) return false;
                if (nextChar == '}' || Constants.STRING_DELIMITERS.contains(nextChar)) return true;
                return prevChar == ':' && bareKeyIsFollowedByColon(self, nextIdx);
            }
            prevIdx--;
        }
        return true;
    }

    private static Integer skipInlineContainer(JsonParser self, int idx) {
        Character openingDelimiter = self.getCharAt(idx);
        if (openingDelimiter == null || !INLINE_CONTAINER_CLOSING.containsKey(openingDelimiter)) {
            return idx;
        }

        char expectedClose = INLINE_CONTAINER_CLOSING.get(openingDelimiter);
        List<Character> stack = new ArrayList<>();
        stack.add(expectedClose);
        int i = idx + 1;

        while (!stack.isEmpty()) {
            Character ch = self.getCharAt(i);
            if (ch == null) return null;

            if (Constants.STRING_DELIMITERS.contains(ch)) {
                char endDelimiter = matchingStringDelimiter(ch);
                int endIdx = self.skipToCharacter(endDelimiter, i + 1);
                if (self.getCharAt(endIdx) == null || self.getCharAt(endIdx) != endDelimiter) {
                    return null;
                }
                i = endIdx;
            } else if (INLINE_CONTAINER_CLOSING.containsKey(ch) && startsNestedInlineContainer(self, i)) {
                stack.add(INLINE_CONTAINER_CLOSING.get(ch));
            } else if (ch == stack.get(stack.size() - 1)) {
                stack.remove(stack.size() - 1);
                if (stack.isEmpty()) {
                    return i + 1;
                }
            }
            i++;
        }

        return null;
    }

    private static int scrollCommentPrefixedMemberStart(JsonParser self, int idx) {
        idx = self.scrollWhitespaces(idx);
        while (true) {
            Character ch = self.getCharAt(idx);
            if (ch == null) return idx;

            if (ch == '#') {
                while (ch != null && ch != '\n' && ch != '\r') {
                    idx++;
                    ch = self.getCharAt(idx);
                }
                idx = self.scrollWhitespaces(idx);
                continue;
            }

            if (ch == '/') {
                Character nextCh = self.getCharAt(idx + 1);
                if (nextCh != null && nextCh == '/') {
                    idx += 2;
                    ch = self.getCharAt(idx);
                    while (ch != null && ch != '\n' && ch != '\r') {
                        idx++;
                        ch = self.getCharAt(idx);
                    }
                    idx = self.scrollWhitespaces(idx);
                    continue;
                }
                if (nextCh != null && nextCh == '*') {
                    idx += 2;
                    while (true) {
                        ch = self.getCharAt(idx);
                        if (ch == null) return idx;
                        Character nextAfterStar = self.getCharAt(idx + 1);
                        if (ch == '*' && nextAfterStar != null && nextAfterStar == '/') {
                            idx += 2;
                            break;
                        }
                        idx++;
                    }
                    idx = self.scrollWhitespaces(idx);
                    continue;
                }
            }
            return idx;
        }
    }

    private static boolean quotedObjectMemberFollows(JsonParser self, int quoteIdx) {
        int commaIdx = self.scrollWhitespaces(quoteIdx + 1);
        Character afterComma = self.getCharAt(commaIdx);
        if (afterComma == null || afterComma != ',') return false;

        int nextMemberIdx = scrollCommentPrefixedMemberStart(self, commaIdx + 1);
        return objectMemberStartsAt(self, nextMemberIdx);
    }

    private static boolean objectMemberStartsAt(JsonParser self, int nextMemberIdx) {
        Character nextMember = self.getCharAt(nextMemberIdx);
        if (nextMember == null || nextMember == '}') return false;

        if (Constants.STRING_DELIMITERS.contains(nextMember)) {
            char keyEndDelimiter = matchingStringDelimiter(nextMember);
            int keyEndIdx = self.skipToCharacter(keyEndDelimiter, nextMemberIdx + 1);
            if (self.getCharAt(keyEndIdx) == null || self.getCharAt(keyEndIdx) != keyEndDelimiter) {
                return false;
            }
            int afterKeyIdx = self.scrollWhitespaces(keyEndIdx + 1);
            Character afterKey = self.getCharAt(afterKeyIdx);
            return afterKey != null && afterKey == ':';
        }

        if (nextMember != null && (Character.isLetterOrDigit(nextMember) || nextMember == '_')) {
            return bareKeyIsFollowedByColon(self, nextMemberIdx);
        }

        return false;
    }

    private static char matchingStringDelimiter(char delimiter) {
        return delimiter == '“' ? '”' : delimiter;
    }

    // ==================== _handle_right_delimiter_candidate ====================

    private static Object[] handleRightDelimiterCandidate(JsonParser self, StringParseState state, char ch) {
        if (state.doubledQuotes) {
            Character nextCh = self.getCharAt(1);
            if (nextCh != null && nextCh == state.rstringDelimiter) {
                self.log("While parsing a string, we found a doubled quote, ignoring it");
                self.setIndex(self.getIndex() + 1);
                return new Object[] {Boolean.TRUE, ch, Boolean.FALSE};
            }
        }

        if (state.missingQuotes && self.getContext().getCurrent() == JsonContext.ContextValues.OBJECT_VALUE) {
            int idx = 1;
            Character nextC = self.getCharAt(idx);
            while (nextC != null && nextC != state.rstringDelimiter && nextC != state.lstringDelimiter) {
                idx++;
                nextC = self.getCharAt(idx);
            }
            if (nextC != null) {
                idx++;
                idx = self.scrollWhitespaces(idx);
                Character after = self.getCharAt(idx);
                if (after != null && after == ':') {
                    self.setIndex(self.getIndex() - 1);
                    self.log("In a string with missing quotes and object value context, I found a delimiter but it turns out it was the beginning on the next key. Stopping here.");
                    return new Object[] {Boolean.FALSE, ch, Boolean.TRUE};
                }
            }
            return new Object[] {Boolean.FALSE, ch, Boolean.FALSE};
        }

        if (state.unmatchedDelimiter) {
            state.unmatchedDelimiter = false;
            Character nextChar = appendLiteralChar(self, state, ch);
            return new Object[] {Boolean.TRUE, nextChar, Boolean.FALSE};
        }

        // Check the next characters
        int idx = 1;
        Character nextC = self.getCharAt(idx);
        boolean checkCommaInObjectValue = true;

        while (nextC != null && nextC != state.rstringDelimiter && nextC != state.lstringDelimiter) {
            if (checkCommaInObjectValue && Character.isLetter(nextC)) {
                checkCommaInObjectValue = false;
            }
            if ((self.getContext().getContext().contains(JsonContext.ContextValues.OBJECT_KEY) && (nextC == ':' || nextC == '}')) ||
                    (self.getContext().getContext().contains(JsonContext.ContextValues.OBJECT_VALUE) && nextC == '}') ||
                    (self.getContext().getContext().contains(JsonContext.ContextValues.ARRAY) && (nextC == ']' || nextC == ',')) ||
                    (checkCommaInObjectValue && self.getContext().getCurrent() == JsonContext.ContextValues.OBJECT_VALUE && nextC == ',')) {
                break;
            }
            idx++;
            nextC = self.getCharAt(idx);
        }

        if (nextC != null && nextC == ',' && self.getContext().getCurrent() == JsonContext.ContextValues.OBJECT_VALUE) {
            idx++;
            idx = self.skipToCharacter(state.rstringDelimiter, idx);
            nextC = self.getCharAt(idx);
            idx++;
            idx = self.scrollWhitespaces(idx);
            nextC = self.getCharAt(idx);
            if (nextC != null && (nextC == '}' || nextC == ',')) {
                self.log("While parsing a string, we found a misplaced quote that would have closed the string but has a different meaning here, ignoring it");
                Character nextChar = appendLiteralChar(self, state, ch);
                return new Object[] {Boolean.TRUE, nextChar, Boolean.FALSE};
            }
        } else if (nextC != null && nextC == state.rstringDelimiter && self.getCharAt(idx - 1) != '\\') {
            if (onlyWhitespaceUntil(self, idx) &&
                    !(self.getContext().getCurrent() == JsonContext.ContextValues.OBJECT_VALUE &&
                            quotedObjectMemberFollows(self, idx))) {
                return new Object[] {Boolean.FALSE, ch, Boolean.TRUE};
            }

            if (self.getContext().getCurrent() == JsonContext.ContextValues.OBJECT_VALUE) {
                if (quotedObjectMemberFollows(self, idx)) {
                    self.log("While parsing a string, we found a misplaced quote that would have closed the string but has a different meaning here, ignoring it");
                    Character nextChar = appendLiteralChar(self, state, ch);
                    return new Object[] {Boolean.TRUE, nextChar, Boolean.FALSE};
                }
                idx = self.skipToCharacter(state.rstringDelimiter, idx + 1);
                idx++;
                nextC = self.getCharAt(idx);
                while (nextC != null && nextC != ':') {
                    if (nextC == ',' || nextC == ']' || nextC == '}' ||
                            (nextC == state.rstringDelimiter && self.getCharAt(idx - 1) != '\\')) {
                        break;
                    }
                    idx++;
                    nextC = self.getCharAt(idx);
                }
                if (nextC == null || nextC != ':') {
                    self.log("While parsing a string, we found a misplaced quote that would have closed the string but has a different meaning here, ignoring it");
                    state.unmatchedDelimiter = !state.unmatchedDelimiter;
                    Character nextChar = appendLiteralChar(self, state, ch);
                    return new Object[] {Boolean.TRUE, nextChar, Boolean.FALSE};
                }
            } else if (self.getContext().getCurrent() == JsonContext.ContextValues.ARRAY) {
                boolean evenDelimiters = (nextC == state.rstringDelimiter);
                while (nextC != null && nextC == state.rstringDelimiter) {
                    idx = self.skipToCharacter(new char[] {state.rstringDelimiter, ']'}, idx + 1);
                    nextC = self.getCharAt(idx);
                    if (nextC == null || nextC != state.rstringDelimiter) {
                        evenDelimiters = false;
                        break;
                    }
                    idx = self.skipToCharacter(new char[] {state.rstringDelimiter, ']'}, idx + 1);
                    nextC = self.getCharAt(idx);
                }
                if (evenDelimiters) {
                    self.log("While parsing a string in Array context, we detected a quoted section that would have closed the string but has a different meaning here, ignoring it");
                    state.unmatchedDelimiter = !state.unmatchedDelimiter;
                    Character nextChar = appendLiteralChar(self, state, ch);
                    return new Object[] {Boolean.TRUE, nextChar, Boolean.FALSE};
                }
                return new Object[] {Boolean.FALSE, ch, Boolean.TRUE};
            } else if (self.getContext().getCurrent() == JsonContext.ContextValues.OBJECT_KEY) {
                self.log("While parsing a string in Object Key context, we detected a quoted section that would have closed the string but has a different meaning here, ignoring it");
                Character nextChar = appendLiteralChar(self, state, ch);
                return new Object[] {Boolean.TRUE, nextChar, Boolean.FALSE};
            }
        }

        return new Object[] {Boolean.FALSE, ch, Boolean.FALSE};
    }

    // ==================== _scan_string_body ====================

    private static Character scanStringBody(JsonParser self, StringParseState state) {
        Character ch = self.getCharAt();

        while (ch != null && ch != state.rstringDelimiter) {
            // Missing quotes handling
            if (state.missingQuotes) {
                if (self.getContext().getCurrent() == JsonContext.ContextValues.OBJECT_KEY &&
                        (ch == ':' || Character.isWhitespace(ch))) {
                    self.log("While parsing a string missing the left delimiter in object key context, we found a :, stopping here");
                    break;
                }
                if (self.getContext().getCurrent() == JsonContext.ContextValues.ARRAY &&
                        (ch == ']' || ch == ',')) {
                    self.log("While parsing a string missing the left delimiter in array context, we found a ] or ,, stopping here");
                    break;
                }
            }

            // Pending inline container
            if (state.pendingInlineContainer && INLINE_CONTAINER_CLOSING.containsKey(ch)) {
                Integer containerEndIdx = skipInlineContainer(self, 0);
                if (containerEndIdx != null) {
                    self.log("While parsing a string in object value context, we found a balanced inline container that belongs to the string, keeping it");
                    state.pendingInlineContainer = false;
                    state.inlineContainerStack.clear();
                    state.stringAcc.append(self.getJsonStr(), self.getIndex(), self.getIndex() + containerEndIdx);
                    self.setIndex(self.getIndex() + containerEndIdx);
                    ch = self.getCharAt();
                    continue;
                }
            }

            // Comma in object value context
            if (!self.isStreamStable() &&
                    self.getContext().getCurrent() == JsonContext.ContextValues.OBJECT_VALUE &&
                    ch == ',' && !state.pendingInlineContainer && state.inlineContainerStack.isEmpty()) {
                String commaClassification = ParseStringHelpers.classifyObjectValueComma(self);
                if ("member".equals(commaClassification)) {
                    self.log("While parsing a string missing the right delimiter in object value context, we found a comma that starts the next object member. Stopping here");
                    break;
                }
                state.pendingInlineContainer = "container".equals(commaClassification);
                self.log("While parsing a string in object value context, we found a comma that belongs to the string, keeping it");
                ch = appendLiteralChar(self, state, ch);
                continue;
            }

            // Inline container stack
            boolean[] containerResult = ParseStringHelpers.updateInlineContainerStack(
                    ch, state.pendingInlineContainer, state.inlineContainerStack);
            state.pendingInlineContainer = containerResult[0];
            if (containerResult[1]) {
                ch = appendLiteralChar(self, state, ch);
                continue;
            }

            // Closing brace in object value context
            if (!self.isStreamStable() &&
                    self.getContext().getCurrent() == JsonContext.ContextValues.OBJECT_VALUE &&
                    ch == '}' && (state.stringAcc.length() == 0 || state.stringAcc.charAt(state.stringAcc.length() - 1) != state.rstringDelimiter)) {
                boolean rstringDelimiterMissing = true;
                self.skipWhitespaces();
                Character nextChar = self.getCharAt(1);
                if (nextChar != null && nextChar == '\\') {
                    rstringDelimiterMissing = false;
                }
                int idx = self.skipToCharacter(state.rstringDelimiter, 1);
                nextChar = self.getCharAt(idx);
                if (nextChar != null) {
                    idx++;
                    idx = self.scrollWhitespaces(idx);
                    nextChar = self.getCharAt(idx);
                    if (nextChar == null || nextChar == ',' || nextChar == '}') {
                        rstringDelimiterMissing = false;
                    } else {
                        idx = self.skipToCharacter(state.lstringDelimiter, idx);
                        nextChar = self.getCharAt(idx);
                        if (nextChar == null) {
                            rstringDelimiterMissing = false;
                        } else {
                            idx = self.scrollWhitespaces(idx + 1);
                            nextChar = self.getCharAt(idx);
                            if (nextChar != null && nextChar != ':') {
                                rstringDelimiterMissing = false;
                            }
                        }
                    }
                } else {
                    idx = self.skipToCharacter(':', 1);
                    nextChar = self.getCharAt(idx);
                    if (nextChar != null) {
                        break;
                    }
                    idx = self.scrollWhitespaces(1);
                    int j = self.skipToCharacter('}', idx);
                    if (j - idx > 1) {
                        rstringDelimiterMissing = false;
                    } else if (self.getCharAt(j) != null) {
                        for (int k = state.stringAcc.length() - 1; k >= 0; k--) {
                            if (state.stringAcc.charAt(k) == '{') {
                                rstringDelimiterMissing = false;
                                break;
                            }
                        }
                    }
                }
                if (rstringDelimiterMissing) {
                    self.log("While parsing a string missing the left delimiter in object value context, we found a , or } and we couldn't determine that a right delimiter was present. Stopping here");
                    break;
                }
            }

            // Closing bracket in array context
            if (!self.isStreamStable() && ch == ']' &&
                    self.getContext().getContext().contains(JsonContext.ContextValues.ARRAY) &&
                    (state.stringAcc.length() == 0 || state.stringAcc.charAt(state.stringAcc.length() - 1) != state.rstringDelimiter)) {
                int idx = self.skipToCharacter(state.rstringDelimiter);
                if (self.getCharAt(idx) == null) {
                    break;
                }
            }

            // Brace before code fence
            if (self.getContext().getCurrent() == JsonContext.ContextValues.OBJECT_VALUE && ch == '}') {
                int idx = self.scrollWhitespaces(1);
                Character nextC = self.getCharAt(idx);
                if (nextC != null && nextC == '`') {
                    Character c1 = self.getCharAt(idx + 1);
                    Character c2 = self.getCharAt(idx + 2);
                    boolean isTripleBacktick = c1 != null && c2 != null && c1 == '`' && c2 == '`';
                    if (isTripleBacktick) {
                        if (braceBeforeCodeFenceBelongsToString(self, state, idx)) {
                            self.log("While parsing a string in object value context, we found a literal fenced snippet after }, keeping it in the string");
                            ch = appendLiteralChar(self, state, ch);
                            continue;
                        }
                        self.log("While parsing a string in object value context, we found a } that closes the object before code fences, stopping here");
                        break;
                    }
                }
                if (nextC == null) {
                    self.log("While parsing a string in object value context, we found a } that closes the object, stopping here");
                    break;
                }
            }

            // Append character
            state.stringAcc.append(ch);
            self.setIndex(self.getIndex() + 1);
            ch = self.getCharAt();

            if (ch == null) {
                if (self.isStreamStable() && state.stringAcc.length() > 0 &&
                        state.stringAcc.charAt(state.stringAcc.length() - 1) == '\\') {
                    state.stringAcc.deleteCharAt(state.stringAcc.length() - 1);
                }
                break;
            }

            // Escape sequence
            if (state.stringAcc.length() > 0 && state.stringAcc.charAt(state.stringAcc.length() - 1) == '\\') {
                Object[] escapeResult = normalizeEscapeSequence(self, state, ch);
                boolean handled = (Boolean) escapeResult[0];
                ch = (Character) escapeResult[1];
                if (handled) continue;
            }

            // Colon in object key context
            if (ch == ':' && !state.missingQuotes && self.getContext().getCurrent() == JsonContext.ContextValues.OBJECT_KEY) {
                int idx = self.skipToCharacter(state.lstringDelimiter, 1);
                Character nextC = self.getCharAt(idx);
                if (nextC != null) {
                    idx++;
                    idx = self.skipToCharacter(state.rstringDelimiter, idx);
                    nextC = self.getCharAt(idx);
                    if (nextC != null) {
                        idx++;
                        idx = self.scrollWhitespaces(idx);
                        Character chAfter = self.getCharAt(idx);
                        if (chAfter != null && (chAfter == ',' || chAfter == '}')) {
                            self.log("While parsing a string missing the right delimiter in object key context, we found a " + chAfter + " stopping here");
                            break;
                        }
                    }
                } else {
                    self.log("While parsing a string missing the right delimiter in object key context, we found a :, stopping here");
                    break;
                }
            }

            // Right delimiter candidate
            if (ch != null && ch == state.rstringDelimiter && state.stringAcc.length() > 0 &&
                    state.stringAcc.charAt(state.stringAcc.length() - 1) != '\\') {
                Object[] delimiterResult = handleRightDelimiterCandidate(self, state, ch);
                boolean handled = (Boolean) delimiterResult[0];
                ch = (Character) delimiterResult[1];
                boolean shouldBreak = (Boolean) delimiterResult[2];
                if (shouldBreak) break;
                if (handled) continue;
            }
        }

        return ch;
    }

    // ==================== _finalize_string_result ====================

    private static String finalizeStringResult(JsonParser self, StringParseState state, Character ch) {
        if (ch != null && state.missingQuotes &&
                self.getContext().getCurrent() == JsonContext.ContextValues.OBJECT_KEY &&
                Character.isWhitespace(ch)) {
            self.log("While parsing a string, handling an extreme corner case in which the LLM added a comment instead of valid string, invalidate the string and return an empty value");
            self.skipWhitespaces();
            Character nextChar = self.getCharAt();
            if (nextChar == null || (nextChar != ':' && nextChar != ',')) {
                return "";
            }
        }

        if (ch == null || ch != state.rstringDelimiter) {
            if (!self.isStreamStable()) {
                self.log("While parsing a string, we missed the closing quote, ignoring");
                // trim trailing whitespace from stringAcc
                String s = state.stringAcc.toString();
                int trimIdx = s.length();
                while (trimIdx > 0 && Character.isWhitespace(s.charAt(trimIdx - 1))) {
                    trimIdx--;
                }
                state.stringAcc.setLength(trimIdx);
            }
        } else {
            self.setIndex(self.getIndex() + 1);
        }

        if (!self.isStreamStable() && (state.missingQuotes ||
                (state.stringAcc.length() > 0 && state.stringAcc.charAt(state.stringAcc.length() - 1) == '\n'))) {
            String s = state.stringAcc.toString();
            int trimIdx = s.length();
            while (trimIdx > 0 && Character.isWhitespace(s.charAt(trimIdx - 1))) {
                trimIdx--;
            }
            state.stringAcc.setLength(trimIdx);
        }

        return state.stringAcc.toString();
    }

    // ==================== _only_whitespace_until ====================

    private static boolean onlyWhitespaceUntil(JsonParser self, int end) {
        for (int j = 1; j < end; j++) {
            Character c = self.getCharAt(j);
            if (c != null && !Character.isWhitespace(c)) {
                return false;
            }
        }
        return true;
    }
}
