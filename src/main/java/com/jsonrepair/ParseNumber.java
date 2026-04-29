package com.jsonrepair;

import com.jsonrepair.utils.JsonContext;
import java.util.Set;

/**
 * Parse JSON number values.
 * Mirrors parse_number.py in the Python json_repair.
 */
public final class ParseNumber {

    private static final Set<Character> NUMBER_CHARS = Set.of(
            '0', '1', '2', '3', '4', '5', '6', '7', '8', '9',
            '-', '.', 'e', 'E', '_');

    private ParseNumber() {}

    /**
     * Parse a JSON number value.
     * Mirrors the Python parse_number function.
     */
    public static Object parseNumber(JsonParser self) {
        StringBuilder numberStr = new StringBuilder();
        Character ch = self.getCharAt();
        boolean isArray = self.getContext().getCurrent() == JsonContext.ContextValues.ARRAY;

        while (ch != null && NUMBER_CHARS.contains(ch) && (!isArray || ch != ',')) {
            if (ch != '_') {
                numberStr.append(ch);
            }
            self.setIndex(self.getIndex() + 1);
            ch = self.getCharAt();
        }

        Character nextChar = self.getCharAt();
        if (nextChar != null && Character.isLetter(nextChar)) {
            self.setIndex(self.getIndex() - numberStr.length());
            return self.parseString();
        }

        String num = numberStr.toString();
        if (!num.isEmpty() && "-eE".indexOf(num.charAt(num.length() - 1)) >= 0) {
            num = num.substring(0, num.length() - 1);
            self.setIndex(self.getIndex() - 1);
        }

        try {
            if (num.contains(",")) {
                return num;
            }
            if (num.contains(".") || num.contains("e") || num.contains("E")) {
                return Double.parseDouble(num);
            }
            return Integer.parseInt(num);
        } catch (NumberFormatException e) {
            return num;
        }
    }
}
