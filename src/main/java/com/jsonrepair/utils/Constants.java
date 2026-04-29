package com.jsonrepair.utils;

import java.util.Set;

/**
 * Constants used throughout the json-repair library.
 * Mirrors constants.py in the Python json_repair.
 */
public final class Constants {

    /** Sentinel object representing a missing/absent JSON value. */
    public static final Object MISSING_VALUE = new Object() {
        @Override
        public String toString() {
            return "<MISSING_VALUE>";
        }
    };

    /** Characters that can delimit JSON strings. */
    public static final Set<Character> STRING_DELIMITERS = Set.of('"', '\'', '“', '”');

    private Constants() {}
}
