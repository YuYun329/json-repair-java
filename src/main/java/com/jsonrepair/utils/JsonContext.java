package com.jsonrepair.utils;

import java.util.ArrayList;
import java.util.List;

/**
 * Tracks parsing context (object key, object value, array) during JSON repair.
 * Mirrors json_context.py in the Python json_repair.
 */
public class JsonContext {

    public enum ContextValues {
        OBJECT_KEY,
        OBJECT_VALUE,
        ARRAY
    }

    private final List<ContextValues> context = new ArrayList<>();
    private ContextValues current = null;
    private boolean empty = true;

    public void enter(ContextValues value) {
        context.add(value);
        current = value;
        empty = false;
    }

    public void reset() {
        if (!context.isEmpty()) {
            context.remove(context.size() - 1);
            current = context.isEmpty() ? null : context.get(context.size() - 1);
            empty = context.isEmpty();
        }
    }

    public void set(ContextValues value) {
        context.add(value);
        current = value;
        empty = false;
    }

    public void clear() {
        context.clear();
        current = null;
        empty = true;
    }

    public ContextValues getCurrent() {
        return current;
    }

    public boolean isEmpty() {
        return empty;
    }

    public List<ContextValues> getContext() {
        return context;
    }
}
