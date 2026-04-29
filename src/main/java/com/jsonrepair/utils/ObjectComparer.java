package com.jsonrepair.utils;

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Utility for comparing parsed JSON objects.
 * Mirrors object_comparer.py in the Python json_repair.
 */
public final class ObjectComparer {

    private ObjectComparer() {}

    /**
     * Recursively compares two objects and ensures their types match and keys/structure match.
     */
    public static boolean isSameObject(Object obj1, Object obj2) {
        if (obj1 == null || obj2 == null) {
            return obj1 == obj2;
        }
        if (obj1.getClass() != obj2.getClass()) {
            return false;
        }
        if (obj1 instanceof Map<?, ?> m1 && obj2 instanceof Map<?, ?> m2) {
            if (m1.size() != m2.size()) return false;
            for (Map.Entry<?, ?> entry : m1.entrySet()) {
                if (!m2.containsKey(entry.getKey())) return false;
                if (!isSameObject(entry.getValue(), m2.get(entry.getKey()))) return false;
            }
            return true;
        }
        if (obj1 instanceof List<?> l1 && obj2 instanceof List<?> l2) {
            if (l1.size() != l2.size()) return false;
            for (int i = 0; i < l1.size(); i++) {
                if (!isSameObject(l1.get(i), l2.get(i))) return false;
            }
            return true;
        }
        return true;
    }

    /**
     * Returns true if value is an empty container (String, List, Map, Set).
     * Returns false for non-containers like null, 0, false, etc.
     */
    public static boolean isStrictlyEmpty(Object value) {
        if (value instanceof String s) return s.isEmpty();
        if (value instanceof List<?> l) return l.isEmpty();
        if (value instanceof Map<?, ?> m) return m.isEmpty();
        if (value instanceof Set<?> s) return s.isEmpty();
        return false;
    }
}
