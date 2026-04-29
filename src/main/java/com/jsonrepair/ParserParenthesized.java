package com.jsonrepair;

import com.jsonrepair.utils.Constants;

/**
 * Handle parenthesized expressions (tuple literals and grouped values).
 * Mirrors parser_parenthesized.py in the Python json_repair.
 */
public final class ParserParenthesized {

    private ParserParenthesized() {}

    /**
     * Return true when the current '(' starts an explicit Python tuple literal.
     * Empty parentheses count as a tuple. A single grouped value like (1) does not.
     */
    public static boolean parenthesizedIsExplicitTuple(JsonParser self) {
        int i = self.getIndex() + 1;
        String jsonStr = self.getJsonStr();
        int n = jsonStr.length();
        int nestedParentheses = 0;
        int squareBrackets = 0;
        int braces = 0;
        Character inQuote = null;
        int backslashes = 0;
        boolean sawTopLevelContent = false;

        while (i < n) {
            char ch = jsonStr.charAt(i);

            if (ch == '\\') {
                backslashes++;
                i++;
                continue;
            }

            if (inQuote != null) {
                if (ch == inQuote && backslashes % 2 == 0) {
                    inQuote = null;
                }
                backslashes = 0;
                i++;
                continue;
            }

            if (Constants.STRING_DELIMITERS.contains(ch) && backslashes % 2 == 0) {
                inQuote = ch;
                sawTopLevelContent = sawTopLevelContent ||
                        (nestedParentheses == 0 && squareBrackets == 0 && braces == 0);
                backslashes = 0;
                i++;
                continue;
            }

            backslashes = 0;

            if (!Character.isWhitespace(ch) && ch != ',' && ch != ')' &&
                    nestedParentheses == 0 && squareBrackets == 0 && braces == 0) {
                sawTopLevelContent = true;
            }

            if (ch == '(') {
                nestedParentheses++;
            } else if (ch == ')') {
                if (nestedParentheses == 0 && squareBrackets == 0 && braces == 0) {
                    return !sawTopLevelContent;
                }
                if (nestedParentheses > 0) {
                    nestedParentheses--;
                }
            } else if (ch == '[') {
                squareBrackets++;
            } else if (ch == ']' && squareBrackets > 0) {
                squareBrackets--;
            } else if (ch == '{') {
                braces++;
            } else if (ch == '}' && braces > 0) {
                braces--;
            } else if (ch == ',' && nestedParentheses == 0 && squareBrackets == 0 && braces == 0) {
                return true;
            }

            i++;
        }

        return !sawTopLevelContent;
    }

    /**
     * Return true when a top-level '(' looks like a standalone value rather than inline prose.
     */
    public static boolean topLevelParenthesizedCanStartValue(JsonParser self) {
        int i = self.getIndex() - 1;
        String jsonStr = self.getJsonStr();
        while (i >= 0) {
            char ch = jsonStr.charAt(i);
            if (ch == '\n' || ch == '\r') break;
            if (!Character.isWhitespace(ch)) return false;
            i--;
        }

        int idx = self.scrollWhitespaces(1);
        Character firstInnerChar = self.getCharAt(idx);
        if (firstInnerChar == null) return false;

        if (firstInnerChar != ')' && firstInnerChar != '{' && firstInnerChar != '[' && firstInnerChar != '(' &&
                !Constants.STRING_DELIMITERS.contains(firstInnerChar) &&
                !Character.isDigit(firstInnerChar) &&
                firstInnerChar != '-' && firstInnerChar != '.' &&
                !jsonStr.substring(self.getIndex() + idx).startsWith("true") &&
                !jsonStr.substring(self.getIndex() + idx).startsWith("null") &&
                !jsonStr.substring(self.getIndex() + idx).startsWith("false")) {
            return false;
        }

        return scanTopLevelParenthesized(self);
    }

    private static boolean scanTopLevelParenthesized(JsonParser self) {
        int i = self.getIndex() + 1;
        String jsonStr = self.getJsonStr();
        int n = jsonStr.length();
        int nestedParentheses = 0;
        int squareBrackets = 0;
        int braces = 0;
        Character inQuote = null;
        int backslashes = 0;

        while (i < n) {
            char ch = jsonStr.charAt(i);

            if (ch == '\\') {
                backslashes++;
                i++;
                continue;
            }

            if (inQuote != null) {
                if (ch == inQuote && backslashes % 2 == 0) {
                    inQuote = null;
                }
                backslashes = 0;
                i++;
                continue;
            }

            if (Constants.STRING_DELIMITERS.contains(ch) && backslashes % 2 == 0) {
                inQuote = ch;
                backslashes = 0;
                i++;
                continue;
            }

            backslashes = 0;

            if (ch == '(') {
                nestedParentheses++;
            } else if (ch == ')') {
                if (nestedParentheses == 0 && squareBrackets == 0 && braces == 0) {
                    i++;
                    while (i < n) {
                        char trailer = jsonStr.charAt(i);
                        if (trailer == '\n' || trailer == '\r') return true;
                        if (!Character.isWhitespace(trailer)) return false;
                        i++;
                    }
                    return true;
                }
                nestedParentheses--;
            } else if (ch == '[') {
                squareBrackets++;
            } else if (ch == ']' && squareBrackets > 0) {
                squareBrackets--;
            } else if (ch == '{') {
                braces++;
            } else if (ch == '}' && braces > 0) {
                braces--;
            }

            i++;
        }

        return true;
    }
}
