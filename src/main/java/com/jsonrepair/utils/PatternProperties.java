package com.jsonrepair.utils;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Match JSON Schema patternProperties using a safe literal+anchor subset.
 * Mirrors pattern_properties.py in the Python json_repair.
 *
 * Supported forms:
 * - "token"      -> key contains token
 * - "^token"     -> key starts with token
 * - "token$"     -> key ends with token
 * - "^token$"    -> key equals token
 */
public final class PatternProperties {

    private static final Set<Character> UNSUPPORTED_REGEX_TOKENS =
            Set.of('.', '^', '$', '*', '+', '?', '{', '}', '[', ']', '|', '(', ')', '\\');

    private PatternProperties() {}

    /**
     * Match JSON Schema patternProperties.
     *
     * @param patternProperties the schema patternProperties map
     * @param key the key to match against
     * @return a pair of (matched schemas list, unsupported patterns list)
     */
    public static MatchResult matchPatternProperties(Map<String, Object> patternProperties, String key) {
        List<Object> matchedSchemas = new ArrayList<>();
        List<String> unsupportedPatterns = new ArrayList<>();

        if (patternProperties == null || patternProperties.isEmpty()) {
            return new MatchResult(matchedSchemas, unsupportedPatterns);
        }

        for (Map.Entry<String, Object> entry : patternProperties.entrySet()) {
            String pattern = entry.getKey();
            Object schema = entry.getValue();

            boolean anchoredStart = pattern.startsWith("^");
            boolean anchoredEnd = pattern.endsWith("$");
            String literal;
            if (anchoredStart && anchoredEnd && pattern.length() >= 2) {
                literal = pattern.substring(1, pattern.length() - 1);
            } else if (anchoredStart) {
                literal = pattern.substring(1);
            } else if (anchoredEnd) {
                literal = pattern.substring(0, pattern.length() - 1);
            } else {
                literal = pattern;
            }

            if (containsUnsupportedToken(literal)) {
                unsupportedPatterns.add(pattern);
                continue;
            }

            boolean isMatch;
            if (anchoredStart && anchoredEnd) {
                isMatch = key.equals(literal);
            } else if (anchoredStart) {
                isMatch = key.startsWith(literal);
            } else if (anchoredEnd) {
                isMatch = key.endsWith(literal);
            } else {
                isMatch = key.contains(literal);
            }

            if (isMatch) {
                matchedSchemas.add(schema);
            }
        }

        return new MatchResult(matchedSchemas, unsupportedPatterns);
    }

    private static boolean containsUnsupportedToken(String literal) {
        if (literal.isEmpty()) return false;
        // The ^ and $ are only supported as anchors, not in the middle of literals
        for (int i = 0; i < literal.length(); i++) {
            char c = literal.charAt(i);
            // For ^ and $, only flag them if they're not at the boundaries
            if (c == '^' || c == '$') return true;
            if (UNSUPPORTED_REGEX_TOKENS.contains(c)) return true;
        }
        return false;
    }

    public record MatchResult(List<Object> matchedSchemas, List<String> unsupportedPatterns) {}
}
