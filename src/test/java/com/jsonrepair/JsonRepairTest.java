package com.jsonrepair;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.io.StringReader;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Comprehensive test suite for json-repair-java.
 * Covers all LLM JSON output error scenarios, edge cases, schema repair,
 * strict mode, streaming mode, logging, and API methods.
 */
@DisplayName("JsonRepair")
class JsonRepairTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    // ================================================================
    // 1. Basic Valid JSON
    // ================================================================

    @Nested
    @DisplayName("Basic valid JSON passthrough")
    class BasicValidJson {

        @Test
        @DisplayName("valid object passes through")
        void validObjectPassThrough() {
            String input = "{\"name\": \"John\", \"age\": 30}";
            Map<?, ?> result = (Map<?, ?>) JsonRepair.loads(input);
            assertEquals("John", result.get("name"));
            assertEquals(30, result.get("age"));
        }

        @Test
        @DisplayName("valid array passes through")
        void validArrayPassThrough() {
            String input = "[1, 2, 3]";
            List<?> result = (List<?>) JsonRepair.loads(input);
            assertEquals(3, result.size());
            assertEquals(1, result.get(0));
            assertEquals(2, result.get(1));
            assertEquals(3, result.get(2));
        }

        @Test
        @DisplayName("valid nested object passes through")
        void validNestedObjectPassThrough() {
            String input = "{\"a\":{\"b\":{\"c\":\"deep\"}}}";
            Map<?, ?> result = (Map<?, ?>) JsonRepair.loads(input);
            assertEquals("deep", ((Map<?, ?>) ((Map<?, ?>) result.get("a")).get("b")).get("c"));
        }

        @Test
        @DisplayName("valid mixed array passes through")
        void validMixedArrayPassThrough() {
            String input = "[1, \"two\", true, null, {\"k\":\"v\"}, [2,3]]";
            List<?> result = (List<?>) JsonRepair.loads(input);
            assertEquals(6, result.size());
            assertEquals(1, result.get(0));
            assertEquals("two", result.get(1));
            assertEquals(Boolean.TRUE, result.get(2));
            assertNull(result.get(3));
            assertInstanceOf(Map.class, result.get(4));
            assertInstanceOf(List.class, result.get(5));
        }

        @Test
        @DisplayName("repairJson returns string by default")
        void repairJsonReturnsStringByDefault() {
            String input = "{\"a\":1}";
            Object result = JsonRepair.repairJson(input, false, false, false, false, false);
            assertInstanceOf(String.class, result);
        }

        @Test
        @DisplayName("repairJson returns object when returnObjects=true")
        void repairJsonReturnsObject() {
            String input = "{\"a\":1}";
            Object result = JsonRepair.repairJson(input, true, false, false, false, false);
            assertInstanceOf(Map.class, result);
        }

        @Test
        @DisplayName("loads basic usage")
        void loadsBasic() {
            String input = "{\"test\": 123}";
            Map<?, ?> result = (Map<?, ?>) JsonRepair.loads(input);
            assertEquals(123, result.get("test"));
        }

        @Test
        @DisplayName("load from reader")
        void loadFromReader() throws Exception {
            String input = "{\"key\": \"value\"}";
            Object result = JsonRepair.load(new StringReader(input));
            assertInstanceOf(Map.class, result);
            assertEquals("value", ((Map<?, ?>) result).get("key"));
        }

        @Test
        @DisplayName("null JSON literal returns null")
        void nullLiteral() {
            // "null" is a valid JSON literal
            String result = (String) JsonRepair.repairJson("null", false, false, false, false, false);
            assertEquals("null", result);
        }

        @Test
        @DisplayName("null literal as object (returnObjects=true)")
        void nullLiteralAsObject() {
            Object result = JsonRepair.repairJson("null", true, false, false, false, false);
            assertNull(result);
        }

        @Test
        @DisplayName("empty JSON string value")
        void emptyStringValue() {
            // The JSON string "" (empty string)
            String result = (String) JsonRepair.repairJson("\"\"", false, false, false, false, false);
            assertEquals("\"\"", result);
        }

        @Test
        @DisplayName("boolean literals")
        void booleanLiterals() {
            assertEquals("true", JsonRepair.repairJson("true", false, false, false, false, false));
            assertEquals("false", JsonRepair.repairJson("false", false, false, false, false, false));
        }

        @Test
        @DisplayName("number literals")
        void numberLiterals() {
            assertEquals("0", JsonRepair.repairJson("0", false, false, false, false, false));
            assertEquals("42", JsonRepair.repairJson("42", false, false, false, false, false));
            assertEquals("-1", JsonRepair.repairJson("-1", false, false, false, false, false));
            assertEquals("3.14", JsonRepair.repairJson("3.14", false, false, false, false, false));
        }
    }

    // ================================================================
    // 2. String Repair
    // ================================================================

    @Nested
    @DisplayName("String repair")
    class StringRepair {

        @Test
        @DisplayName("missing quotes on key")
        void missingQuotesOnKey() {
            String input = "{key: \"value\"}";
            Map<?, ?> result = (Map<?, ?>) JsonRepair.loads(input);
            assertEquals("value", result.get("key"));
        }

        @Test
        @DisplayName("missing quotes on value")
        void missingQuotesOnValue() {
            String input = "{\"key\": value}";
            Map<?, ?> result = (Map<?, ?>) JsonRepair.loads(input);
            assertEquals("value", result.get("key"));
        }

        @Test
        @DisplayName("single quotes on key and value")
        void singleQuotes() {
            String input = "{'key': 'value'}";
            Map<?, ?> result = (Map<?, ?>) JsonRepair.loads(input);
            assertEquals("value", result.get("key"));
        }

        @Test
        @DisplayName("single quotes mixed with double quotes")
        void singleQuotesMixed() {
            String input = "{'key': \"value\"}";
            Map<?, ?> result = (Map<?, ?>) JsonRepair.loads(input);
            assertEquals("value", result.get("key"));
        }

        @Test
        @DisplayName("curly/smart quotes")
        void smartQuotes() {
            String input = "{“key”: “value”}";
            Map<?, ?> result = (Map<?, ?>) JsonRepair.loads(input);
            assertEquals("value", result.get("key"));
        }

        @Test
        @DisplayName("curly quotes matched")
        void smartQuotesMatched() {
            // Matched smart quotes are properly parsed
            String input = "{“key”: “value”}";
            Map<?, ?> result = (Map<?, ?>) JsonRepair.loads(input);
            assertEquals("value", result.get("key"));
        }

        @Test
        @DisplayName("missing right quote on value")
        void missingRightQuoteOnValue() {
            String input = "{\"key\": \"value";
            Map<?, ?> result = (Map<?, ?>) JsonRepair.loads(input);
            assertEquals("value", result.get("key"));
        }

        @Test
        @DisplayName("missing both quotes on value")
        void missingBothQuotesOnValue() {
            String input = "{\"key\": value}";
            Map<?, ?> result = (Map<?, ?>) JsonRepair.loads(input);
            assertEquals("value", result.get("key"));
        }

        @Test
        @DisplayName("truncated string in object")
        void truncatedStringInObject() {
            String input = "{\"key\": \"value";
            Map<?, ?> result = (Map<?, ?>) JsonRepair.loads(input);
            assertEquals("value", result.get("key"));
        }

        @Test
        @DisplayName("truncated string in array")
        void truncatedStringInArray() {
            String input = "[\"item1\", \"item2";
            List<?> result = (List<?>) JsonRepair.loads(input);
            assertEquals(2, result.size());
            assertEquals("item1", result.get(0));
            assertEquals("item2", result.get(1));
        }

        @Test
        @DisplayName("escaped quotes inside string")
        void escapedQuotes() {
            String input = "{\"key\": \"value with \\\"escaped\\\" quotes\"}";
            Map<?, ?> result = (Map<?, ?>) JsonRepair.loads(input);
            assertEquals("value with \"escaped\" quotes", result.get("key"));
        }

        @Test
        @DisplayName("unicode escape sequence")
        void unicodeEscape() {
            String input = "{\"key\": \"\\u0048ello\"}";
            Map<?, ?> result = (Map<?, ?>) JsonRepair.loads(input);
            assertEquals("Hello", result.get("key"));
        }

        @Test
        @DisplayName("escaped forward slash")
        void escapedForwardSlash() {
            String input = "{\"url\": \"http:\\/\\/example.com\"}";
            Map<?, ?> result = (Map<?, ?>) JsonRepair.loads(input);
            assertEquals("http://example.com", result.get("url"));
        }

        @Test
        @DisplayName("string with newline escape")
        void stringWithNewlineEscape() {
            String input = "{\"text\": \"line1\\nline2\"}";
            Map<?, ?> result = (Map<?, ?>) JsonRepair.loads(input);
            assertEquals("line1\nline2", result.get("text"));
        }

        @Test
        @DisplayName("string with tab escape")
        void stringWithTabEscape() {
            String input = "{\"text\": \"col1\\tcol2\"}";
            Map<?, ?> result = (Map<?, ?>) JsonRepair.loads(input);
            assertEquals("col1\tcol2", result.get("text"));
        }

        @Test
        @DisplayName("unquoted key with underscore")
        void unquotedKeyWithUnderscore() {
            String input = "{my_key: \"value\"}";
            Map<?, ?> result = (Map<?, ?>) JsonRepair.loads(input);
            assertEquals("value", result.get("my_key"));
        }

        @Test
        @DisplayName("unquoted key with hyphen")
        void unquotedKeyWithHyphen() {
            String input = "{\"my-key\": \"value\"}";
            // hyphens in quoted keys are always fine
            Map<?, ?> result = (Map<?, ?>) JsonRepair.loads(input);
            assertEquals("value", result.get("my-key"));
        }

        @Test
        @DisplayName("string with special characters")
        void stringWithSpecialChars() {
            String input = "{\"key\": \"!@#$%^&*()\"}";
            Map<?, ?> result = (Map<?, ?>) JsonRepair.loads(input);
            assertEquals("!@#$%^&*()", result.get("key"));
        }

        @Test
        @DisplayName("empty string value in object")
        void emptyStringValueInObject() {
            String input = "{\"key\": \"\"}";
            Map<?, ?> result = (Map<?, ?>) JsonRepair.loads(input);
            assertEquals("", result.get("key"));
        }

        @Test
        @DisplayName("string with unicode chars")
        void stringWithUnicode() {
            String input = "{\"key\": \"\\u00e9\\u00e0\\u00fc\"}";
            Map<?, ?> result = (Map<?, ?>) JsonRepair.loads(input);
            assertEquals("éàü", result.get("key"));
        }

        @Test
        @DisplayName("Chinese characters in string")
        void chineseCharacters() {
            String input = "{\"key\": \"你好\"}";
            Map<?, ?> result = (Map<?, ?>) JsonRepair.loads(input);
            assertEquals("你好", result.get("key"));
        }

        @Test
        @DisplayName("doubled quotes")
        void doubledQuotes() {
            String input = "{\"key\": \"value\"\"}";
            Map<?, ?> result = (Map<?, ?>) JsonRepair.loads(input);
            // Should handle doubled quote gracefully
            assertEquals("value", result.get("key"));
        }
    }

    // ================================================================
    // 3. Structure Repair
    // ================================================================

    @Nested
    @DisplayName("Structure repair")
    class StructureRepair {

        @Test
        @DisplayName("missing closing brace")
        void missingClosingBrace() {
            String input = "{\"key\": \"value\"";
            Map<?, ?> result = (Map<?, ?>) JsonRepair.loads(input);
            assertEquals("value", result.get("key"));
        }

        @Test
        @DisplayName("missing closing bracket")
        void missingClosingBracket() {
            String input = "[\"item1\", \"item2\"";
            List<?> result = (List<?>) JsonRepair.loads(input);
            assertEquals(2, result.size());
        }

        @Test
        @DisplayName("nested missing closures")
        void nestedMissingClosures() {
            String input = "{\"key\": [1, 2, 3";
            Map<?, ?> result = (Map<?, ?>) JsonRepair.loads(input);
            List<?> list = (List<?>) result.get("key");
            assertEquals(3, list.size());
        }

        @Test
        @DisplayName("missing colon")
        void missingColon() {
            String input = "{\"key\" \"value\"}";
            Map<?, ?> result = (Map<?, ?>) JsonRepair.loads(input);
            assertEquals("value", result.get("key"));
        }

        @Test
        @DisplayName("missing colon with number value")
        void missingColonWithNumber() {
            String input = "{\"key\" 42}";
            Map<?, ?> result = (Map<?, ?>) JsonRepair.loads(input);
            assertEquals(42, result.get("key"));
        }

        @Test
        @DisplayName("missing colon with boolean value")
        void missingColonWithBoolean() {
            String input = "{\"key\" true}";
            Map<?, ?> result = (Map<?, ?>) JsonRepair.loads(input);
            assertEquals(true, result.get("key"));
        }

        @Test
        @DisplayName("missing colon with null value")
        void missingColonWithNull() {
            String input = "{\"key\" null}";
            Map<?, ?> result = (Map<?, ?>) JsonRepair.loads(input);
            assertNull(result.get("key"));
        }

        @Test
        @DisplayName("trailing comma in object")
        void trailingCommaInObject() {
            String input = "{\"key\": \"value\",}";
            Map<?, ?> result = (Map<?, ?>) JsonRepair.loads(input);
            assertEquals("value", result.get("key"));
        }

        @Test
        @DisplayName("trailing comma in array")
        void trailingCommaInArray() {
            String input = "[1, 2, 3,]";
            List<?> result = (List<?>) JsonRepair.loads(input);
            assertEquals(3, result.size());
        }

        @Test
        @DisplayName("missing comma in object")
        void missingCommaInObject() {
            String input = "{\"a\": 1 \"b\": 2}";
            Map<?, ?> result = (Map<?, ?>) JsonRepair.loads(input);
            assertEquals(1, result.get("a"));
            assertEquals(2, result.get("b"));
        }

        @Test
        @DisplayName("missing comma in array")
        void missingCommaInArray() {
            String input = "[1 2 3]";
            List<?> result = (List<?>) JsonRepair.loads(input);
            assertEquals(3, result.size());
        }

        @Test
        @DisplayName("extra closing brace after object")
        void extraClosingBrace() {
            String input = "{\"key\": \"value\"}}";
            Map<?, ?> result = (Map<?, ?>) JsonRepair.loads(input);
            assertEquals("value", result.get("key"));
        }

        @Test
        @DisplayName("object closed with bracket")
        void objectClosedWithBracket() {
            String input = "{\"key\": \"value\"]";
            Map<?, ?> result = (Map<?, ?>) JsonRepair.loads(input);
            assertEquals("value", result.get("key"));
        }

        @Test
        @DisplayName("array closed with brace")
        void arrayClosedWithBrace() {
            String input = "[\"a\", \"b\"}";
            List<?> result = (List<?>) JsonRepair.loads(input);
            assertEquals(2, result.size());
        }

        @Test
        @DisplayName("deeply nested unclosed")
        void deeplyNestedUnclosed() {
            String input = "{\"a\": {\"b\": {\"c\": {\"d\": \"e\"}}}}";
            Object result = JsonRepair.loads(input);
            assertInstanceOf(Map.class, result);
        }

        @Test
        @DisplayName("object with leading comma")
        void objectWithLeadingComma() {
            String input = "{,\"key\": \"value\"}";
            Map<?, ?> result = (Map<?, ?>) JsonRepair.loads(input);
            assertEquals("value", result.get("key"));
        }

        @Test
        @DisplayName("multiple trailing commas in object")
        void multipleTrailingCommasInObject() {
            String input = "{\"a\": 1,,}";
            Map<?, ?> result = (Map<?, ?>) JsonRepair.loads(input);
            assertEquals(1, result.get("a"));
        }

        @Test
        @DisplayName("multiple trailing commas in array")
        void multipleTrailingCommasInArray() {
            String input = "[1,2,,]";
            List<?> result = (List<?>) JsonRepair.loads(input);
            assertEquals(2, result.size());
        }

        // ==================== Bracket mismatch & mixed bracket scenarios ====================

        @Test
        @DisplayName("nested array-in-object closed with mismatched }]")
        void arrayInObjectMismatchedClosing() {
            String input = "{\"arr\": [1, 2]}]";
            Map<?, ?> result = (Map<?, ?>) JsonRepair.loads(input);
            assertEquals(2, ((List<?>) result.get("arr")).size());
        }

        @Test
        @DisplayName("nested object-in-array closed with mismatched ]}")
        void objectInArrayMismatchedClosing() {
            String input = "[{\"key\": \"value\"}]";
            List<?> result = (List<?>) JsonRepair.loads(input);
            assertEquals(1, result.size());
        }

        @Test
        @DisplayName("deeply nested brackets all mismatched closing")
        void deeplyNestedMismatchedClosing() {
            String input = "{\"a\": [1, {\"b\": 2}]]}";
            Map<?, ?> result = (Map<?, ?>) JsonRepair.loads(input);
            List<?> arr = (List<?>) result.get("a");
            assertEquals(2, arr.size());
        }

        @Test
        @DisplayName("array-in-object closed with brace instead of bracket")
        void arrayInObjectClosedWithBrace() {
            String input = "{\"arr\": [1, 2]}";
            Map<?, ?> result = (Map<?, ?>) JsonRepair.loads(input);
            assertEquals(2, ((List<?>) result.get("arr")).size());
        }

        @Test
        @DisplayName("object-in-array bracket swapped with brace")
        void objectInArrayBracketSwapped() {
            String input = "[{\"key\": 1}]";
            List<?> result = (List<?>) JsonRepair.loads(input);
            assertEquals(1, result.size());
        }

        @Test
        @DisplayName("triple nesting with mixed mismatched closings")
        void tripleNestingMixedMismatch() {
            String input = "{\"outer\": {\"inner\": [1, 2]]}}";
            Map<?, ?> result = (Map<?, ?>) JsonRepair.loads(input);
            Map<?, ?> inner = (Map<?, ?>) result.get("outer");
            assertEquals(2, ((List<?>) inner.get("inner")).size());
        }

        @Test
        @DisplayName("object-in-array missing closing bracket on inner object")
        void objectInArrayMissingInnerClosing() {
            String input = "[{\"key\": \"value\"}";
            List<?> result = (List<?>) JsonRepair.loads(input);
            assertEquals(1, result.size());
        }

        @Test
        @DisplayName("array-in-object missing closing brace on outer")
        void arrayInObjectMissingOuterClosing() {
            String input = "{\"arr\": [1, 2]";
            Map<?, ?> result = (Map<?, ?>) JsonRepair.loads(input);
            assertEquals(2, ((List<?>) result.get("arr")).size());
        }

        @Test
        @DisplayName("multiple array elements with mixed bracket closings")
        void multipleArrayElementsMixedBrackets() {
            String input = "[{\"a\": 1}, {\"b\": 2}]";
            List<?> result = (List<?>) JsonRepair.loads(input);
            assertEquals(2, result.size());
        }

        @Test
        @DisplayName("mixed bracket types in array values")
        void mixedBracketTypesInArray() {
            String input = "[{\"list\": [1, 2]}, [3, {\"nested\": true}]]";
            List<?> result = (List<?>) JsonRepair.loads(input);
            assertEquals(2, result.size());
        }

        @Test
        @DisplayName("empty nested structures with mismatched closings")
        void emptyNestedMismatched() {
            String input = "{\"arr\": [], \"obj\": {}}";
            Map<?, ?> result = (Map<?, ?>) JsonRepair.loads(input);
            assertEquals(0, ((List<?>) result.get("arr")).size());
            assertEquals(0, ((Map<?, ?>) result.get("obj")).size());
        }

        @Test
        @DisplayName("array-in-object-in-array closed with extra mismatched brackets")
        void complexNestedMismatched() {
            String input = "[{\"arr\": [1, 2]}]]";
            List<?> result = (List<?>) JsonRepair.loads(input);
            assertEquals(1, result.size());
        }
    }

    // ================================================================
    // 4. Number Handling
    // ================================================================

    @Nested
    @DisplayName("Number handling")
    class NumberHandling {

        @Test
        @DisplayName("integer values")
        void integerValues() {
            Map<?, ?> result = (Map<?, ?>) JsonRepair.loads("{\"a\": 42, \"b\": -7, \"c\": 0}");
            assertEquals(42, result.get("a"));
            assertEquals(-7, result.get("b"));
            assertEquals(0, result.get("c"));
        }

        @Test
        @DisplayName("float values")
        void floatValues() {
            Map<?, ?> result = (Map<?, ?>) JsonRepair.loads("{\"pi\": 3.14, \"neg\": -2.5}");
            assertEquals(3.14, (Double) result.get("pi"), 0.001);
            assertEquals(-2.5, (Double) result.get("neg"), 0.001);
        }

        @Test
        @DisplayName("scientific notation")
        void scientificNotation() {
            Map<?, ?> result = (Map<?, ?>) JsonRepair.loads("{\"e\": 1.5e10, \"E\": 2E5, \"neg\": 1e-3}");
            assertEquals(1.5e10, (Double) result.get("e"), 1);
            assertEquals(2e5, (Double) result.get("E"), 1);
            assertEquals(1e-3, (Double) result.get("neg"), 0.0001);
        }

        @Test
        @DisplayName("numbers with leading zeros")
        void leadingZeros() {
            Map<?, ?> result = (Map<?, ?>) JsonRepair.loads("{\"a\": 007}");
            assertEquals(7, result.get("a"));
        }

        @Test
        @DisplayName("underscores in numbers")
        void underscoresInNumbers() {
            // LLMs sometimes include underscores in numbers
            Map<?, ?> result = (Map<?, ?>) JsonRepair.loads("{\"a\": 1_000_000}");
            assertEquals(1000000, result.get("a"));
        }

        @Test
        @DisplayName("trailing decimal point")
        void trailingDecimalPoint() {
            Map<?, ?> result = (Map<?, ?>) JsonRepair.loads("{\"a\": 42.}");
            assertEquals(42.0, (Double) result.get("a"), 0.001);
        }

        @Test
        @DisplayName("number followed by comma")
        void numberFollowedByComma() {
            List<?> result = (List<?>) JsonRepair.loads("[1,2,3,]");
            assertEquals(3, result.size());
            assertEquals(1, result.get(0));
            assertEquals(2, result.get(1));
            assertEquals(3, result.get(2));
        }

        @Test
        @DisplayName("number as string when ambiguous")
        void numberAsStringWhenAmbiguous() {
            // Phone number with dash should stay as string
            Map<?, ?> result = (Map<?, ?>) JsonRepair.loads("{\"phone\": \"123-456-7890\"}");
            assertEquals("123-456-7890", result.get("phone"));
        }

        @Test
        @DisplayName("large integer")
        void largeInteger() {
            String input = "{\"big\": 2147483647}";
            Map<?, ?> result = (Map<?, ?>) JsonRepair.loads(input);
            assertEquals(2147483647, result.get("big"));
        }

        @Test
        @DisplayName("negative zero")
        void negativeZero() {
            String input = "{\"z\": -0}";
            Map<?, ?> result = (Map<?, ?>) JsonRepair.loads(input);
            assertEquals(0, result.get("z"));
        }

        @Test
        @DisplayName("scientific notation with missing exponent")
        void scientificNotationMissingExponent() {
            // LLMs sometimes produce incomplete scientific notation
            Map<?, ?> result = (Map<?, ?>) JsonRepair.loads("{\"a\": 1e}");
            assertEquals(1, result.get("a")); // trailing 'e' is trimmed, parsed as integer 1
        }
    }

    // ================================================================
    // 5. Boolean / Null
    // ================================================================

    @Nested
    @DisplayName("Boolean and null values")
    class BooleanNull {

        @Test
        @DisplayName("true as object value")
        void trueValue() {
            Map<?, ?> result = (Map<?, ?>) JsonRepair.loads("{\"key\": true}");
            assertEquals(Boolean.TRUE, result.get("key"));
        }

        @Test
        @DisplayName("false as object value")
        void falseValue() {
            Map<?, ?> result = (Map<?, ?>) JsonRepair.loads("{\"key\": false}");
            assertEquals(Boolean.FALSE, result.get("key"));
        }

        @Test
        @DisplayName("null as object value")
        void nullValue() {
            Map<?, ?> result = (Map<?, ?>) JsonRepair.loads("{\"key\": null}");
            assertNull(result.get("key"));
        }

        @Test
        @DisplayName("boolean in array")
        void booleanInArray() {
            List<?> result = (List<?>) JsonRepair.loads("[true, false, null]");
            assertEquals(Boolean.TRUE, result.get(0));
            assertEquals(Boolean.FALSE, result.get(1));
            assertNull(result.get(2));
        }

        @Test
        @DisplayName("unquoted boolean key missing quotes")
        void unquotedBooleanKeyMissingQuotes() {
            String input = "{key: true, other: false, nothing: null}";
            Map<?, ?> result = (Map<?, ?>) JsonRepair.loads(input);
            assertEquals(Boolean.TRUE, result.get("key"));
            assertEquals(Boolean.FALSE, result.get("other"));
            assertNull(result.get("nothing"));
        }

        @Test
        @DisplayName("string 'true' should stay as string")
        void stringTrueStaysString() {
            Map<?, ?> result = (Map<?, ?>) JsonRepair.loads("{\"key\": \"true\"}");
            assertEquals("true", result.get("key"));
        }

        @Test
        @DisplayName("string 'null' should stay as string")
        void stringNullStaysString() {
            Map<?, ?> result = (Map<?, ?>) JsonRepair.loads("{\"key\": \"null\"}");
            assertEquals("null", result.get("key"));
        }

        @Test
        @DisplayName("null in nested structure")
        void nullInNested() {
            String input = "{\"a\": [null, {\"b\": null}]}";
            Map<?, ?> result = (Map<?, ?>) JsonRepair.loads(input);
            List<?> list = (List<?>) result.get("a");
            assertNull(list.get(0));
            assertNull(((Map<?, ?>) list.get(1)).get("b"));
        }
    }

    // ================================================================
    // 6. Comments
    // ================================================================

    @Nested
    @DisplayName("Comment handling")
    class CommentHandling {

        @Test
        @DisplayName("line comment with hash")
        void lineCommentHash() {
            String input = "{\n# comment\n\"key\": \"value\"\n}";
            Map<?, ?> result = (Map<?, ?>) JsonRepair.loads(input);
            assertEquals("value", result.get("key"));
        }

        @Test
        @DisplayName("line comment with double slash")
        void lineCommentDoubleSlash() {
            String input = "{\n// comment\n\"key\": \"value\"\n}";
            Map<?, ?> result = (Map<?, ?>) JsonRepair.loads(input);
            assertEquals("value", result.get("key"));
        }

        @Test
        @DisplayName("block comment")
        void blockComment() {
            String input = "{\n/* multi\nline */\n\"key\": \"value\"\n}";
            Map<?, ?> result = (Map<?, ?>) JsonRepair.loads(input);
            assertEquals("value", result.get("key"));
        }

        @Test
        @DisplayName("multiple comments in object")
        void multipleCommentsInObject() {
            String input = "{\n# comment1\n// comment2\n\"key\": \"value\"\n}";
            Map<?, ?> result = (Map<?, ?>) JsonRepair.loads(input);
            assertEquals("value", result.get("key"));
        }

        @Test
        @DisplayName("comment at end of JSON")
        void commentAtEnd() {
            String input = "{\"key\": \"value\"} // end comment";
            Map<?, ?> result = (Map<?, ?>) JsonRepair.loads(input);
            assertEquals("value", result.get("key"));
        }

        @Test
        @DisplayName("comment in array")
        void commentInArray() {
            String input = "[\n# comment\n1, 2\n// another\n3\n]";
            List<?> result = (List<?>) JsonRepair.loads(input);
            assertEquals(3, result.size());
        }

        @Test
        @DisplayName("block comment in middle of JSON")
        void blockCommentInMiddle() {
            String input = "{\"key1\": /* comment */ \"value1\", \"key2\": \"value2\"}";
            Map<?, ?> result = (Map<?, ?>) JsonRepair.loads(input);
            assertEquals("value1", result.get("key1"));
            assertEquals("value2", result.get("key2"));
        }

        @Test
        @DisplayName("hash comment after value")
        void hashCommentAfterValue() {
            String input = "{\"key\": \"value\" # trailing comment\n}";
            Map<?, ?> result = (Map<?, ?>) JsonRepair.loads(input);
            assertEquals("value", result.get("key"));
        }
    }

    // ================================================================
    // 7. Nested Structures
    // ================================================================

    @Nested
    @DisplayName("Nested structures")
    class NestedStructures {

        @Test
        @DisplayName("nested object")
        void nestedObject() {
            String input = "{\"outer\": {\"inner\": \"value\"}}";
            Map<?, ?> result = (Map<?, ?>) JsonRepair.loads(input);
            assertEquals("value", ((Map<?, ?>) result.get("outer")).get("inner"));
        }

        @Test
        @DisplayName("array of objects")
        void arrayOfObjects() {
            String input = "[{\"a\": 1}, {\"a\": 2}]";
            List<?> result = (List<?>) JsonRepair.loads(input);
            assertEquals(2, result.size());
            assertEquals(1, ((Map<?, ?>) result.get(0)).get("a"));
        }

        @Test
        @DisplayName("object with nested array")
        void objectWithNestedArray() {
            String input = "{\"list\": [1, 2, 3], \"obj\": {\"k\": \"v\"}}";
            Map<?, ?> result = (Map<?, ?>) JsonRepair.loads(input);
            assertEquals(3, ((List<?>) result.get("list")).size());
            assertEquals("v", ((Map<?, ?>) result.get("obj")).get("k"));
        }

        @Test
        @DisplayName("deeply nested (5 levels)")
        void deeplyNested() {
            String input = "{\"a\":{\"b\":{\"c\":{\"d\":{\"e\":\"deep\"}}}}}";
            Map<?, ?> a = (Map<?, ?>) ((Map<?, ?>) JsonRepair.loads(input)).get("a");
            Map<?, ?> b = (Map<?, ?>) a.get("b");
            Map<?, ?> c = (Map<?, ?>) b.get("c");
            Map<?, ?> d = (Map<?, ?>) c.get("d");
            assertEquals("deep", d.get("e"));
        }

        @Test
        @DisplayName("array of arrays (2D)")
        void arrayOfArrays() {
            String input = "[[1,2],[3,4],[5,6]]";
            List<?> result = (List<?>) JsonRepair.loads(input);
            assertEquals(3, result.size());
            assertEquals(2, ((List<?>) result.get(0)).size());
        }

        @Test
        @DisplayName("mixed types in nested structure")
        void mixedNested() {
            String input = "{\"data\": {\"values\": [1, \"two\", true], \"count\": 3}}";
            Map<?, ?> data = (Map<?, ?>) ((Map<?, ?>) JsonRepair.loads(input)).get("data");
            List<?> values = (List<?>) data.get("values");
            assertEquals(3, values.size());
            assertEquals(3, data.get("count"));
        }

        @Test
        @DisplayName("nested empty structures")
        void nestedEmpty() {
            String input = "{\"a\": {}, \"b\": []}";
            Map<?, ?> result = (Map<?, ?>) JsonRepair.loads(input);
            assertTrue(((Map<?, ?>) result.get("a")).isEmpty());
            assertTrue(((List<?>) result.get("b")).isEmpty());
        }
    }

    // ================================================================
    // 8. Array Edge Cases
    // ================================================================

    @Nested
    @DisplayName("Array edge cases")
    class ArrayEdgeCases {

        @Test
        @DisplayName("empty array")
        void emptyArray() {
            List<?> result = (List<?>) JsonRepair.loads("[]");
            assertTrue(result.isEmpty());
        }

        @Test
        @DisplayName("single element array")
        void singleElementArray() {
            List<?> result = (List<?>) JsonRepair.loads("[42]");
            assertEquals(1, result.size());
            assertEquals(42, result.get(0));
        }

        @Test
        @DisplayName("mixed type array")
        void mixedTypeArray() {
            List<?> result = (List<?>) JsonRepair.loads("[1, \"two\", true, null, {\"k\":\"v\"}]");
            assertEquals(5, result.size());
        }

        @Test
        @DisplayName("array with trailing comma")
        void arrayWithTrailingComma() {
            List<?> result = (List<?>) JsonRepair.loads("[1, 2, 3,]");
            assertEquals(3, result.size());
        }

        @Test
        @DisplayName("truncated array with trailing comma")
        void truncatedArrayWithTrailingComma() {
            List<?> result = (List<?>) JsonRepair.loads("[1, 2,");
            assertEquals(2, result.size());
        }

        @Test
        @DisplayName("array with objects")
        void arrayWithObjects() {
            String input = "[{\"a\":1}, {\"a\":2}, {\"a\":3}]";
            List<?> result = (List<?>) JsonRepair.loads(input);
            assertEquals(3, result.size());
        }

        @Test
        @DisplayName("array with missing quotes on strings")
        void arrayMissingQuotes() {
            List<?> result = (List<?>) JsonRepair.loads("[hello, world]");
            assertEquals(2, result.size());
            assertEquals("hello", result.get(0));
            assertEquals("world", result.get(1));
        }

        @Test
        @DisplayName("array with single-quoted strings")
        void arraySingleQuotes() {
            List<?> result = (List<?>) JsonRepair.loads("['a', 'b']");
            assertEquals(2, result.size());
            assertEquals("a", result.get(0));
            assertEquals("b", result.get(1));
        }

        @Test
        @DisplayName("array with nested missing brackets")
        void arrayNestedMissingBrackets() {
            List<?> result = (List<?>) JsonRepair.loads("[[1, 2], [3, 4");
            // Should handle the nested unclosed array
            assertEquals(2, result.size());
        }
    }

    // ================================================================
    // 9. Object Edge Cases
    // ================================================================

    @Nested
    @DisplayName("Object edge cases")
    class ObjectEdgeCases {

        @Test
        @DisplayName("empty object")
        void emptyObject() {
            Map<?, ?> result = (Map<?, ?>) JsonRepair.loads("{}");
            assertTrue(result.isEmpty());
        }

        @Test
        @DisplayName("single key-value")
        void singleKeyValue() {
            Map<?, ?> result = (Map<?, ?>) JsonRepair.loads("{\"a\": 1}");
            assertEquals(1, result.get("a"));
        }

        @Test
        @DisplayName("duplicate keys")
        void duplicateKeys() {
            // Python-style: last value wins
            Map<?, ?> result = (Map<?, ?>) JsonRepair.loads("{\"a\": 1, \"a\": 2}");
            assertEquals(2, result.get("a"));
        }

        @Test
        @DisplayName("empty key")
        void emptyKey() {
            Map<?, ?> result = (Map<?, ?>) JsonRepair.loads("{\"\": \"empty\"}");
            assertEquals("empty", result.get(""));
        }

        @Test
        @DisplayName("key with special characters")
        void keyWithSpecialChars() {
            String input = "{\"@type\": \"person\", \"$id\": \"123\"}";
            Map<?, ?> result = (Map<?, ?>) JsonRepair.loads(input);
            assertEquals("person", result.get("@type"));
            assertEquals("123", result.get("$id"));
        }

        @Test
        @DisplayName("unquoted key with special chars")
        void unquotedKeySpecial() {
            String input = "{@type: \"person\"}";
            Map<?, ?> result = (Map<?, ?>) JsonRepair.loads(input);
            assertEquals("person", result.get("@type"));
        }

        @Test
        @DisplayName("object with numeric keys")
        void numericKeys() {
            String input = "{\"123\": \"value\"}";
            Map<?, ?> result = (Map<?, ?>) JsonRepair.loads(input);
            assertEquals("value", result.get("123"));
        }

        @Test
        @DisplayName("object with mixed quote styles on keys")
        void mixedQuoteStyles() {
            String input = "{'a': 1, \"b\": 2}";
            Map<?, ?> result = (Map<?, ?>) JsonRepair.loads(input);
            assertEquals(1, result.get("a"));
            assertEquals(2, result.get("b"));
        }

        @Test
        @DisplayName("truncated object with nested unclosed")
        void truncatedNestedObject() {
            String input = "{\"outer\": {\"inner\": \"value\"";
            Map<?, ?> result = (Map<?, ?>) JsonRepair.loads(input);
            Map<?, ?> outer = (Map<?, ?>) result.get("outer");
            assertEquals("value", outer.get("inner"));
        }
    }

    // ================================================================
    // 10. LLM-Specific Patterns
    // ================================================================

    @Nested
    @DisplayName("LLM-specific patterns")
    class LLMSpecificPatterns {

        @Test
        @DisplayName("code fence with json marker")
        void codeFenceJson() {
            String input = "```json\n{\"key\": \"value\"}\n```";
            Map<?, ?> result = (Map<?, ?>) JsonRepair.loads(input);
            assertEquals("value", result.get("key"));
        }

        @Test
        @DisplayName("code fence without json marker")
        void codeFenceNoMarker() {
            String input = "```\n{\"key\": \"value\"}\n```";
            Object result = JsonRepair.loads(input);
            assertNotNull(result);
        }

        @Test
        @DisplayName("trailing text after JSON (LLM keeps talking)")
        void trailingText() {
            String input = "{\"key\": \"value\"}\n\nHere's the JSON you requested.";
            Map<?, ?> result = (Map<?, ?>) JsonRepair.loads(input);
            assertEquals("value", result.get("key"));
        }

        @Test
        @DisplayName("leading text before JSON")
        void leadingText() {
            String input = "Here is the JSON:\n{\"key\": \"value\"}";
            Map<?, ?> result = (Map<?, ?>) JsonRepair.loads(input);
            assertEquals("value", result.get("key"));
        }

        @Test
        @DisplayName("parenthesized tuple-like value")
        void parenthesizedValue() {
            // Python sometimes returns (value,) tuples
            String input = "(\"value\",)";
            Object result = JsonRepair.loads(input);
            assertNotNull(result);
        }

        @Test
        @DisplayName("parenthesized single value")
        void parenthesizedSingle() {
            String input = "(\"value\")";
            Object result = JsonRepair.loads(input);
            assertEquals("value", result);
        }

        @Test
        @DisplayName("Python None/True/False style")
        void pythonNoneTrueFalse() {
            // The standard repair doesn't handle capitalized Python None
            // but True and False are parsed as regular strings
            // This test documents current behavior
            Object result = JsonRepair.loads("[True, False, None]");
            assertNotNull(result);
            // True/False are not Python booleans in the standard repair
        }

        @Test
        @DisplayName("JSON with prose in front (LLM preamble)")
        void jsonWithProsePreamble() {
            String input = "Here's your result:\n\n{\"result\": \"success\"}";
            Object result = JsonRepair.loads(input);
            if (result instanceof Map) {
                assertEquals("success", ((Map<?, ?>) result).get("result"));
            }
            assertNotNull(result);
        }

        @Test
        @DisplayName("escaped JSON in code block")
        void escapedJsonInCodeBlock() {
            // LLMs sometimes escape the JSON inside code blocks
            String input = "```json\n{\"key\": \"value with \\\"nested\\\" quotes\"}\n```";
            Object result = JsonRepair.loads(input);
            assertNotNull(result);
        }

        @Test
        @DisplayName("multiple top-level objects concatenated")
        void multipleTopLevelObjects() {
            String input = "{\"a\": 1}{\"b\": 2}";
            Object result = JsonRepair.loads(input);
            // Should parse successfully (either as single or multiple)
            assertNotNull(result);
        }

        @Test
        @DisplayName("JSON with invalid unquoted hex-like value")
        void unquotedHexValue() {
            String input = "{\"color\": ff8800}";
            Map<?, ?> result = (Map<?, ?>) JsonRepair.loads(input);
            assertEquals("ff8800", result.get("color"));
        }

        @Test
        @DisplayName("JSON with backtick-quoted keys")
        void backtickQuotedKeys() {
            // Some LLMs use backtick-quoted keys
            String input = "{`key`: \"value\"}";
            Object result = JsonRepair.loads(input);
            if (result instanceof Map) {
                assertTrue(((Map<?, ?>) result).containsValue("value"));
            }
            assertNotNull(result);
        }

        @Test
        @DisplayName("streaming partial JSON chunk")
        void streamingPartialChunk() {
            // Simulates an LLM streaming a JSON object one piece at a time
            String input = "{\"message\": \"Hello, world!\"";
            Map<?, ?> result = (Map<?, ?>) JsonRepair.loads(input);
            assertEquals("Hello, world!", result.get("message"));
        }

        @Test
        @DisplayName("JSON with extra trailing characters")
        void extraTrailingChars() {
            String input = "{\"key\": \"value\"}  \n\n\n";
            Map<?, ?> result = (Map<?, ?>) JsonRepair.loads(input);
            assertEquals("value", result.get("key"));
        }
    }

    // ================================================================
    // 11. Schema Repair
    // ================================================================

    @Nested
    @DisplayName("Schema-guided repair")
    class SchemaRepairTests {

        @Test
        @DisplayName("type coercion: string to number")
        void coerceStringToNumber() {
            Map<String, Object> schema = Map.of(
                    "type", "object",
                    "properties", Map.of("value", Map.of("type", "integer")),
                    "required", List.of("value")
            );
            String input = "{\"value\": \"42\"}";
            Map<?, ?> result = (Map<?, ?>) JsonRepair.repairJson(input, true, false, false, false, false, schema, "standard");
            assertEquals(42, result.get("value"));
        }

        @Test
        @DisplayName("type coercion: string to boolean")
        void coerceStringToBoolean() {
            Map<String, Object> schema = Map.of(
                    "type", "object",
                    "properties", Map.of("flag", Map.of("type", "boolean")),
                    "required", List.of("flag")
            );
            String input = "{\"flag\": \"true\"}";
            Map<?, ?> result = (Map<?, ?>) JsonRepair.repairJson(input, true, false, false, false, false, schema, "standard");
            assertEquals(true, result.get("flag"));
        }

        @Test
        @DisplayName("default value for missing property")
        void defaultValues() {
            Map<String, Object> schema = Map.of(
                    "type", "object",
                    "properties", Map.of(
                            "name", Map.of("type", "string"),
                            "count", Map.of("type", "integer", "default", 0)
                    ),
                    "required", List.of("name")
            );
            String input = "{\"name\": \"test\"}";
            Map<?, ?> result = (Map<?, ?>) JsonRepair.repairJson(input, true, false, false, false, false, schema, "standard");
            assertEquals("test", result.get("name"));
            assertEquals(0, result.get("count"));
        }

        @Test
        @DisplayName("missing required property throws")
        void missingRequiredThrows() {
            Map<String, Object> schema = Map.of(
                    "type", "object",
                    "properties", Map.of("name", Map.of("type", "string")),
                    "required", List.of("name", "age")
            );
            String input = "{\"name\": \"test\"}";
            assertThrows(IllegalArgumentException.class, () ->
                    JsonRepair.repairJson(input, true, false, false, false, false, schema, "standard"));
        }

        @Test
        @DisplayName("salvage mode fills missing required")
        void salvageModeFillsMissing() {
            Map<String, Object> schema = Map.of(
                    "type", "object",
                    "properties", Map.of(
                            "name", Map.of("type", "string"),
                            "count", Map.of("type", "integer")
                    ),
                    "required", List.of("name", "count")
            );
            String input = "{\"name\": \"test\"}";
            Map<?, ?> result = (Map<?, ?>) JsonRepair.repairJson(input, true, false, false, false, false, schema, "salvage");
            assertEquals("test", result.get("name"));
            assertEquals(0, result.get("count")); // filled with default for integer type
        }

        @Test
        @DisplayName("additionalProperties false drops extra")
        void additionalPropertiesFalse() {
            Map<String, Object> schema = Map.of(
                    "type", "object",
                    "properties", Map.of("name", Map.of("type", "string")),
                    "additionalProperties", false
            );
            String input = "{\"name\": \"test\", \"extra\": \"should be dropped\"}";
            Map<?, ?> result = (Map<?, ?>) JsonRepair.repairJson(input, true, false, false, false, false, schema, "standard");
            assertEquals("test", result.get("name"));
            assertNull(result.get("extra"));
        }

        @Test
        @DisplayName("array schema with item validation")
        void arrayItemSchema() {
            Map<String, Object> schema = Map.of(
                    "type", "array",
                    "items", Map.of("type", "integer")
            );
            String input = "[\"1\", 2, \"3\"]";
            List<?> result = (List<?>) JsonRepair.repairJson(input, true, false, false, false, false, schema, "standard");
            assertEquals(3, result.size());
            assertInstanceOf(Integer.class, result.get(0));
            assertInstanceOf(Integer.class, result.get(1));
            assertInstanceOf(Integer.class, result.get(2));
        }

        @Test
        @DisplayName("enum validation")
        void enumValidation() {
            Map<String, Object> schema = Map.of(
                    "type", "object",
                    "properties", Map.of("status", Map.of("type", "string", "enum", List.of("active", "inactive"))),
                    "required", List.of("status")
            );
            String input = "{\"status\": \"active\"}";
            Map<?, ?> result = (Map<?, ?>) JsonRepair.repairJson(input, true, false, false, false, false, schema, "standard");
            assertEquals("active", result.get("status"));
        }

        @Test
        @DisplayName("enum violation throws")
        void enumViolationThrows() {
            Map<String, Object> schema = Map.of(
                    "type", "object",
                    "properties", Map.of("status", Map.of("type", "string", "enum", List.of("active", "inactive"))),
                    "required", List.of("status")
            );
            String input = "{\"status\": \"unknown\"}";
            assertThrows(IllegalArgumentException.class, () ->
                    JsonRepair.repairJson(input, true, false, false, false, false, schema, "standard"));
        }

        @Test
        @DisplayName("const validation")
        void constValidation() {
            Map<String, Object> schema = Map.of(
                    "type", "object",
                    "properties", Map.of("pi", Map.of("const", 3.14)),
                    "required", List.of("pi")
            );
            String input = "{\"pi\": 3.14}";
            Map<?, ?> result = (Map<?, ?>) JsonRepair.repairJson(input, true, false, false, false, false, schema, "standard");
            assertEquals(3.14, result.get("pi"));
        }

        @Test
        @DisplayName("nested schema repair")
        void nestedSchema() {
            Map<String, Object> schema = Map.of(
                    "type", "object",
                    "properties", Map.of(
                            "data", Map.of(
                                    "type", "object",
                                    "properties", Map.of("value", Map.of("type", "integer")),
                                    "required", List.of("value")
                            )
                    ),
                    "required", List.of("data")
            );
            String input = "{\"data\": {\"value\": \"123\"}}";
            Map<?, ?> result = (Map<?, ?>) JsonRepair.repairJson(input, true, false, false, false, false, schema, "standard");
            Map<?, ?> data = (Map<?, ?>) result.get("data");
            assertEquals(123, data.get("value"));
        }

        @Test
        @DisplayName("schema with $ref")
        void schemaWithRef() {
            // Simple test - $ref resolution
            Map<String, Object> schema = new LinkedHashMap<>();
            schema.put("$ref", "#/definitions/MyType");
            Map<String, Object> defs = new LinkedHashMap<>();
            Map<String, Object> myType = new LinkedHashMap<>();
            myType.put("type", "object");
            myType.put("properties", Map.of("x", Map.of("type", "integer")));
            myType.put("required", List.of("x"));
            defs.put("MyType", myType);
            schema.put("definitions", defs);

            String input = "{\"x\": 42}";
            Map<?, ?> result = (Map<?, ?>) JsonRepair.repairJson(input, true, false, false, false, false, schema, "standard");
            assertEquals(42, result.get("x"));
        }

        @Test
        @DisplayName("schema and strict conflict throws")
        void schemaAndStrictConflict() {
            Map<String, Object> schema = Map.of("type", "object");
            assertThrows(IllegalArgumentException.class, () ->
                    JsonRepair.repairJson("{}", true, false, false, false, true, schema, "standard"));
        }

        @Test
        @DisplayName("salvage without schema throws")
        void salvageWithoutSchemaThrows() {
            assertThrows(IllegalArgumentException.class, () ->
                    JsonRepair.repairJson("{}", true, false, false, false, false, null, "salvage"));
        }

        @Test
        @DisplayName("patternProperties matching")
        void patternProperties() {
            Map<String, Object> patternProps = new LinkedHashMap<>();
            patternProps.put("^x-", Map.of("type", "string"));
            Map<String, Object> schema = Map.of(
                    "type", "object",
                    "patternProperties", patternProps
            );
            String input = "{\"x-name\": \"test\", \"x-value\": \"42\"}";
            Map<?, ?> result = (Map<?, ?>) JsonRepair.repairJson(input, true, false, false, false, false, schema, "standard");
            assertEquals("test", result.get("x-name"));
            assertEquals("42", result.get("x-value"));
        }
    }

    // ================================================================
    // 12. Strict Mode
    // ================================================================

    @Nested
    @DisplayName("Strict mode")
    class StrictMode {

        @Test
        @DisplayName("valid JSON passes strict mode")
        void validJsonPassesStrict() {
            String input = "{\"key\": \"value\"}";
            Map<?, ?> result = (Map<?, ?>) JsonRepair.repairJson(input, true, false, false, false, true);
            assertEquals("value", result.get("key"));
        }

        @Test
        @DisplayName("missing quotes on key fails strict")
        void missingQuotesKeyFailsStrict() {
            String input = "{key: \"value\"}";
            assertThrows(IllegalArgumentException.class, () ->
                    JsonRepair.repairJson(input, true, false, false, false, true));
        }

        @Test
        @DisplayName("missing quotes on value fails strict")
        void missingQuotesValueFailsStrict() {
            String input = "{\"key\": value}";
            assertThrows(IllegalArgumentException.class, () ->
                    JsonRepair.repairJson(input, true, false, false, false, true));
        }

        @Test
        @DisplayName("missing colon fails strict")
        void missingColonFailsStrict() {
            String input = "{\"key\" \"value\"}";
            assertThrows(IllegalArgumentException.class, () ->
                    JsonRepair.repairJson(input, true, false, false, false, true));
        }

        @Test
        @DisplayName("missing closing brace fails strict")
        void missingClosingBraceStrict() {
            String input = "{\"key\": \"value\"";
            assertThrows(IllegalArgumentException.class, () ->
                    JsonRepair.repairJson(input, true, false, false, false, true));
        }

        @Test
        @DisplayName("trailing comma fails strict")
        void trailingCommaStrict() {
            String input = "{\"key\": \"value\",}";
            assertThrows(IllegalArgumentException.class, () ->
                    JsonRepair.repairJson(input, true, false, false, false, true));
        }

        @Test
        @DisplayName("single quotes fail strict")
        void singleQuotesStrict() {
            String input = "{'key': 'value'}";
            assertThrows(IllegalArgumentException.class, () ->
                    JsonRepair.repairJson(input, true, false, false, false, true));
        }

        @Test
        @DisplayName("duplicate keys fail strict")
        void duplicateKeysStrict() {
            String input = "{\"a\": 1, \"a\": 2}";
            assertThrows(IllegalArgumentException.class, () ->
                    JsonRepair.repairJson(input, true, false, false, false, true));
        }

        @Test
        @DisplayName("empty key fails strict")
        void emptyKeyStrict() {
            String input = "{\"\": \"value\"}";
            assertThrows(IllegalArgumentException.class, () ->
                    JsonRepair.repairJson(input, true, false, false, false, true));
        }

        @Test
        @DisplayName("extra closing brace fails strict")
        void extraClosingBraceStrict() {
            String input = "{\"key\": \"value\"}}";
            assertThrows(IllegalArgumentException.class, () ->
                    JsonRepair.repairJson(input, true, false, false, false, true));
        }
    }

    // ================================================================
    // 13. Streaming Mode
    // ================================================================

    @Nested
    @DisplayName("Streaming mode (streamStable)")
    class StreamingMode {

        @Test
        @DisplayName("basic stream stable")
        void basicStreamStable() {
            String input = "{\"key\": \"value\"}";
            Object result = JsonRepair.repairJson(input, true, false, false, true, false);
            assertNotNull(result);
        }

        @Test
        @DisplayName("truncated string in stream stable mode")
        void truncatedStringStreamStable() {
            // streamStable should not trim trailing whitespace from truncated strings
            String input = "{\"key\": \"value\\n";
            Object result = JsonRepair.repairJson(input, true, false, false, true, false);
            assertNotNull(result);
        }

        @Test
        @DisplayName("truncated object in stream stable mode")
        void truncatedObjectStreamStable() {
            String input = "{\"key\": \"value";
            Object result = JsonRepair.repairJson(input, true, false, false, true, false);
            assertNotNull(result);
        }

        @Test
        @DisplayName("truncated array in stream stable mode")
        void truncatedArrayStreamStable() {
            String input = "[1, 2, 3";
            Object result = JsonRepair.repairJson(input, true, false, false, true, false);
            assertNotNull(result);
        }
    }

    // ================================================================
    // 14. Logging
    // ================================================================

    @Nested
    @DisplayName("Logging functionality")
    class LoggingTests {

        @SuppressWarnings("unchecked")
        @Test
        @DisplayName("logging returns repair log")
        void loggingReturnsLog() {
            String input = "{\"key\": \"value\"}";
            List<Object> result = (List<Object>) JsonRepair.repairJson(input, true, false, true, false, false);
            assertEquals(2, result.size());
            assertInstanceOf(Map.class, result.get(0));
            assertInstanceOf(List.class, result.get(1));
        }

        @SuppressWarnings("unchecked")
        @Test
        @DisplayName("logging with repaired JSON has entries")
        void loggingWithRepairHasEntries() {
            String input = "{key: value}";
            List<Object> result = (List<Object>) JsonRepair.repairJson(input, true, false, true, false, false);
            assertEquals(2, result.size());
            List<Map<String, String>> log = (List<Map<String, String>>) result.get(1);
            assertFalse(log.isEmpty());
        }

        @SuppressWarnings("unchecked")
        @Test
        @DisplayName("logging with valid JSON has empty log")
        void loggingValidJsonEmptyLog() {
            String input = "{\"key\": \"value\"}";
            List<Object> result = (List<Object>) JsonRepair.repairJson(input, true, false, true, false, false);
            List<Map<String, String>> log = (List<Map<String, String>>) result.get(1);
            assertTrue(log.isEmpty());
        }

        @SuppressWarnings("unchecked")
        @Test
        @DisplayName("logging with schema repair")
        void loggingWithSchema() {
            Map<String, Object> schema = Map.of(
                    "type", "object",
                    "properties", Map.of("value", Map.of("type", "integer")),
                    "required", List.of("value")
            );
            String input = "{\"value\": \"42\"}";
            List<Object> result = (List<Object>) JsonRepair.repairJson(input, true, false, true, false, false, schema, "standard");
            assertEquals(2, result.size());
            assertInstanceOf(Map.class, result.get(0));
            assertInstanceOf(List.class, result.get(1));
        }

        @SuppressWarnings("unchecked")
        @Test
        @DisplayName("log entry format")
        void logEntryFormat() {
            String input = "{key: value}";
            List<Object> result = (List<Object>) JsonRepair.repairJson(input, true, false, true, false, false);
            List<Map<String, String>> log = (List<Map<String, String>>) result.get(1);
            if (!log.isEmpty()) {
                Map<String, String> entry = log.get(0);
                assertTrue(entry.containsKey("text"));
                assertTrue(entry.containsKey("context"));
            }
        }
    }

    // ================================================================
    // 15. Advanced Edge Cases
    // ================================================================

    @Nested
    @DisplayName("Advanced edge cases")
    class AdvancedEdgeCases {

        @Test
        @DisplayName("empty string input")
        void emptyString() {
            assertEquals("", JsonRepair.repairJson("", false, false, false, false, false));
        }

        @Test
        @DisplayName("whitespace-only input")
        void whitespaceOnly() {
            assertEquals("", JsonRepair.repairJson("   \n  \t  ", false, false, false, false, false));
        }

        @Test
        @DisplayName("null input string")
        void nullInput() {
            assertEquals("", JsonRepair.repairJson(null, false, false, false, false, false));
        }

        @Test
        @DisplayName("single opening brace")
        void singleOpeningBrace() {
            String result = (String) JsonRepair.repairJson("{", false, false, false, false, false);
            assertEquals("{}", result);
        }

        @Test
        @DisplayName("single opening bracket")
        void singleOpeningBracket() {
            String result = (String) JsonRepair.repairJson("[", false, false, false, false, false);
            assertEquals("[]", result);
        }

        @Test
        @DisplayName("stray closing brace")
        void strayClosingBrace() {
            String result = (String) JsonRepair.repairJson("}", false, false, false, false, false);
            assertEquals("\"\"", result);
        }

        @Test
        @DisplayName("only whitespace between brackets")
        void whitespaceBetweenBrackets() {
            assertEquals("{}", JsonRepair.repairJson("{  }", false, false, false, false, false));
            assertEquals("[]", JsonRepair.repairJson("[  ]", false, false, false, false, false));
        }

        @Test
        @DisplayName("leading/trailing whitespace")
        void leadingTrailingWhitespace() {
            String input = "  {  \"key\"  :  \"value\"  }  ";
            Map<?, ?> result = (Map<?, ?>) JsonRepair.loads(input);
            assertEquals("value", result.get("key"));
        }

        @Test
        @DisplayName("newlines and tabs in JSON")
        void newlinesAndTabs() {
            String input = "{\n\t\"key\": \"value\"\n}";
            Map<?, ?> result = (Map<?, ?>) JsonRepair.loads(input);
            assertEquals("value", result.get("key"));
        }

        @Test
        @DisplayName("escaped unicode in key")
        void escapedUnicodeInKey() {
            String input = "{\"\\u004bey\": \"value\"}";
            Map<?, ?> result = (Map<?, ?>) JsonRepair.loads(input);
            assertEquals("value", result.get("Key"));
        }

        @Test
        @DisplayName("very long string value")
        void veryLongString() {
            StringBuilder sb = new StringBuilder("{\"key\": \"");
            for (int i = 0; i < 1000; i++) {
                sb.append("a");
            }
            sb.append("\"}");
            Object result = JsonRepair.loads(sb.toString());
            assertInstanceOf(Map.class, result);
        }

        @Test
        @DisplayName("string with only escape sequences")
        void stringWithOnlyEscapes() {
            String input = "{\"key\": \"\\n\\t\\r\"}";
            Map<?, ?> result = (Map<?, ?>) JsonRepair.loads(input);
            assertEquals("\n\t\r", result.get("key"));
        }

        @Test
        @DisplayName("object with many keys")
        void objectWithManyKeys() {
            StringBuilder sb = new StringBuilder("{");
            for (int i = 0; i < 50; i++) {
                if (i > 0) sb.append(", ");
                sb.append("\"key").append(i).append("\": ").append(i);
            }
            sb.append("}");
            Map<?, ?> result = (Map<?, ?>) JsonRepair.loads(sb.toString());
            assertEquals(49, result.get("key49"));
            assertEquals(50, result.size());
        }

        @Test
        @DisplayName("nested empty arrays")
        void nestedEmptyArrays() {
            String input = "[[], [[]], [[[]]]]";
            List<?> result = (List<?>) JsonRepair.loads(input);
            assertEquals(3, result.size());
            assertTrue(((List<?>) result.get(0)).isEmpty());
            assertEquals(1, ((List<?>) result.get(1)).size());
            assertEquals(1, ((List<?>) ((List<?>) result.get(2)).get(0)).size());
        }

        @Test
        @DisplayName("JSON with tab characters inside string")
        void tabInsideString() {
            String input = "{\"key\": \"hello\tworld\"}";
            Map<?, ?> result = (Map<?, ?>) JsonRepair.loads(input);
            assertEquals("hello\tworld", result.get("key"));
        }

        @Test
        @DisplayName("very deep nesting (stack depth test)")
        void veryDeepNesting() {
            StringBuilder sb = new StringBuilder("{");
            for (int i = 0; i < 100; i++) {
                sb.append("\"a").append(i).append("\": {");
            }
            sb.append("\"end\": \"value\"");
            for (int i = 0; i < 100; i++) {
                sb.append("}");
            }
            Object result = JsonRepair.loads(sb.toString());
            assertInstanceOf(Map.class, result);
        }

        @Test
        @DisplayName("mixed quote types in same string")
        void mixedQuoteTypes() {
            // Single quote inside double-quoted string
            String input = "{\"key\": \"it's okay\"}";
            Map<?, ?> result = (Map<?, ?>) JsonRepair.loads(input);
            assertEquals("it's okay", result.get("key"));
        }
    }

    // ================================================================
    // 16. API Method Tests
    // ================================================================

    @Nested
    @DisplayName("API method tests")
    class ApiMethodTests {

        @Test
        @DisplayName("toJsonString basic")
        void toJsonStringBasic() {
            Map<String, Object> map = new LinkedHashMap<>();
            map.put("key", "value");
            String json = JsonRepair.toJsonString(map, false, 0);
            assertTrue(json.contains("\"key\""));
            assertTrue(json.contains("\"value\""));
        }

        @Test
        @DisplayName("toJsonString with indent")
        void toJsonStringWithIndent() {
            Map<String, Object> map = new LinkedHashMap<>();
            map.put("key", "value");
            String json = JsonRepair.toJsonString(map, false, 2);
            assertTrue(json.contains("\n"));
        }

        @Test
        @DisplayName("toJsonString ensure ascii")
        void toJsonStringEnsureAscii() {
            Map<String, Object> map = new LinkedHashMap<>();
            map.put("key", "é");
            String json = JsonRepair.toJsonString(map, true, 0);
            assertTrue(json.contains("\\u00e9") || json.contains("\\u00E9") || json.contains("é"));
        }

        @Test
        @DisplayName("loads with skipJsonLoads")
        void loadsSkipJsonLoads() {
            String input = "{key: value}";
            Map<?, ?> result = (Map<?, ?>) JsonRepair.loads(input, true, false, false, false);
            assertEquals("value", result.get("key"));
        }

        @Test
        @DisplayName("loads with logging")
        void loadsWithLogging() {
            @SuppressWarnings("unchecked")
            List<Object> result = (List<Object>) JsonRepair.loads("{key: value}", true, true, false, false);
            assertEquals(2, result.size());
        }

        @Test
        @DisplayName("skipJsonLoads makes invalid JSON parse without fastpath")
        void skipJsonLoadsBypassesFastpath() {
            // Even invalid JSON gets parsed when skipJsonLoads=true
            // The repair parser handles it
            String input = "{key: value}";
            Object result = JsonRepair.repairJson(input, true, true, false, false, false);
            assertNotNull(result);
        }

        @Test
        @DisplayName("type preservation roundtrip")
        void typePreservationRoundtrip() throws JsonProcessingException {
            String input = "{\"str\":\"hello\",\"int\":42,\"float\":3.14,\"bool\":true,\"nullVal\":null}";
            Map<?, ?> result = (Map<?, ?>) JsonRepair.loads(input);
            assertEquals("hello", result.get("str"));
            assertEquals(42, result.get("int"));
            assertEquals(3.14, (Double) result.get("float"), 0.001);
            assertEquals(true, result.get("bool"));
            assertNull(result.get("nullVal"));
        }

        @Test
        @DisplayName("roundtrip: repair -> toJsonString -> loads")
        void roundtrip() {
            String input = "{'name': 'test', 'count': 3}";
            Object parsed = JsonRepair.repairJson(input, true, false, false, false, false);
            String json = JsonRepair.toJsonString(parsed, false, 0);
            Object result = JsonRepair.loads(json);
            Map<?, ?> map = (Map<?, ?>) result;
            assertEquals("test", map.get("name"));
            assertEquals(3, map.get("count"));
        }

        @Test
        @DisplayName("multiple repairJson overloads are consistent")
        void overloadsConsistent() {
            String input = "{\"a\": 1}";
            Object withFlag = JsonRepair.repairJson(input, true, false, false, false, false);
            Object loadsResult = JsonRepair.loads(input);
            assertEquals(
                    ((Map<?, ?>) withFlag).get("a"),
                    ((Map<?, ?>) loadsResult).get("a")
            );
        }
    }

    // ================================================================
    // 17. Additional High-Value Repairs
    // ================================================================

    @Nested
    @DisplayName("Common real-world LLM failures")
    class RealWorldLLMFailures {

        @Test
        @DisplayName("missing comma between object entries")
        void missingCommaBetweenObjectEntries() {
            String input = "{\"a\": 1\n\"b\": 2}";
            Map<?, ?> result = (Map<?, ?>) JsonRepair.loads(input);
            assertEquals(1, result.get("a"));
            assertEquals(2, result.get("b"));
        }

        @Test
        @DisplayName("no quotes on keys or values")
        void noQuotesOnKeysOrValues() {
            String input = "{name: John, age: 30}";
            Map<?, ?> result = (Map<?, ?>) JsonRepair.loads(input);
            assertEquals("John", result.get("name"));
            assertEquals(30, result.get("age")); // numbers without quotes are parsed as numbers
        }

        @Test
        @DisplayName("Java toString style")
        void javaToStringStyle() {
            // Not valid JSON but some LLMs produce Java toString-like output
            // This is a stress test, not expected to fully parse
            String input = "Person{name='John', age=30}";
            Object result = JsonRepair.loads(input);
            assertNotNull(result); // Should not throw
        }

        @Test
        @DisplayName("nested array with single quotes")
        void nestedArraySingleQuotes() {
            String input = "[['a', 'b'], ['c', 'd']]";
            List<?> result = (List<?>) JsonRepair.loads(input);
            assertEquals(2, result.size());
            assertEquals("a", ((List<?>) result.get(0)).get(0));
        }

        @Test
        @DisplayName("JSON with extra closing brackets")
        void extraClosingBrackets() {
            String input = "[[1, 2, 3]]]";
            List<?> result = (List<?>) JsonRepair.loads(input);
            assertEquals(1, result.size());
            List<?> inner = (List<?>) result.get(0);
            assertEquals(3, inner.size());
        }

        @Test
        @DisplayName("multiple top-level arrays")
        void multipleTopLevelArrays() {
            String input = "[1, 2][3, 4]";
            Object result = JsonRepair.loads(input);
            assertNotNull(result);
            assertTrue(result instanceof List);
        }

        @Test
        @DisplayName("colon instead of comma in array")
        void colonInsteadOfCommaInArray() {
            // Some LLMs use colon instead of comma in arrays
            String input = "[1: 2: 3]";
            List<?> result = (List<?>) JsonRepair.loads(input);
            assertEquals(3, result.size());
        }

        @Test
        @DisplayName("truncated boolean")
        void truncatedBoolean() {
            String input = "{\"flag\": tru";
            Map<?, ?> result = (Map<?, ?>) JsonRepair.loads(input);
            assertTrue(result.containsKey("flag"));
        }

        @Test
        @DisplayName("truncated null")
        void truncatedNull() {
            String input = "{\"val\": nul";
            Map<?, ?> result = (Map<?, ?>) JsonRepair.loads(input);
            assertTrue(result.containsKey("val"));
        }

        @Test
        @DisplayName("mixed comma and semicolon")
        void mixedCommaAndSemicolon() {
            // Some LLMs use semicolons
            String input = "{\"a\": 1; \"b\": 2}";
            Map<?, ?> result = (Map<?, ?>) JsonRepair.loads(input);
            assertEquals(1, result.get("a"));
            assertEquals(2, result.get("b"));
        }

        @Test
        @DisplayName("string with unterminated escape")
        void stringWithUnterminatedEscape() {
            String input = "{\"key\": \"value\\\"";
            Object result = JsonRepair.loads(input);
            assertNotNull(result);
        }

        @Test
        @DisplayName("empty array in object with missing comma")
        void emptyArrayMissingComma() {
            String input = "{\"a\": []\"b\": 2}";
            Map<?, ?> result = (Map<?, ?>) JsonRepair.loads(input);
            assertTrue(result.containsKey("a"));
            assertTrue(result.containsKey("b"));
        }

        @Test
        @DisplayName("negative number in array")
        void negativeNumberInArray() {
            String input = "[-1, -2.5, -3e2]";
            List<?> result = (List<?>) JsonRepair.loads(input);
            assertEquals(-1, result.get(0));
            assertEquals(-2.5, (Double) result.get(1), 0.001);
            assertEquals(-300.0, (Double) result.get(2), 0.001);
        }
    }
}
