package com.jsonrepair;

import com.jsonrepair.utils.JsonContext;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Parse code-like comments (#, //, /* ... *​/).
 * Mirrors parse_comment.py in the Python json_repair.
 */
public final class ParseComment {

    private ParseComment() {}

    /**
     * Parse a comment and return the next JSON value.
     * Comments are skipped and the parser continues to parse the actual JSON.
     */
    public static Object parseComment(JsonParser self) {
        while (true) {
            Character ch = self.getCharAt();

            Set<Character> terminationChars = new HashSet<>();
            terminationChars.add('\n');
            terminationChars.add('\r');

            if (self.getContext().getContext().contains(JsonContext.ContextValues.ARRAY)) {
                terminationChars.add(']');
            }
            if (self.getContext().getContext().contains(JsonContext.ContextValues.OBJECT_VALUE)) {
                terminationChars.add('}');
            }
            if (self.getContext().getContext().contains(JsonContext.ContextValues.OBJECT_KEY)) {
                terminationChars.add(':');
            }

            if (ch != null && ch == '#') {
                StringBuilder comment = new StringBuilder();
                while (ch != null && !terminationChars.contains(ch)) {
                    comment.append(ch);
                    self.setIndex(self.getIndex() + 1);
                    ch = self.getCharAt();
                }
                self.log("Found line comment: " + comment + ", ignoring");
            } else if (ch != null && ch == '/') {
                Character nextChar = self.getCharAt(1);
                if (nextChar != null && nextChar == '/') {
                    StringBuilder comment = new StringBuilder("//");
                    self.setIndex(self.getIndex() + 2);
                    ch = self.getCharAt();
                    while (ch != null && !terminationChars.contains(ch)) {
                        comment.append(ch);
                        self.setIndex(self.getIndex() + 1);
                        ch = self.getCharAt();
                    }
                    self.log("Found line comment: " + comment + ", ignoring");
                } else if (nextChar != null && nextChar == '*') {
                    StringBuilder comment = new StringBuilder("/*");
                    self.setIndex(self.getIndex() + 2);
                    while (true) {
                        ch = self.getCharAt();
                        if (ch == null) {
                            self.log("Reached end-of-string while parsing block comment; unclosed block comment.");
                            break;
                        }
                        comment.append(ch);
                        self.setIndex(self.getIndex() + 1);
                        if (comment.toString().endsWith("*/")) {
                            break;
                        }
                    }
                    self.log("Found block comment: " + comment + ", ignoring");
                } else {
                    self.setIndex(self.getIndex() + 1);
                }
            }

            // After consuming a comment, continue to parse the actual JSON value.
            // This handles comments between key and value, inside arrays, etc.
            self.skipWhitespaces();
            Character next = self.getCharAt();
            if (next != null && (next == '#' || next == '/')) {
                // Another comment follows — loop back
                if (self.getContext().isEmpty()) continue;
                return parseComment(self);
            }
            return self.parseJson(null, "$");
        }
    }
}
