# json-repair-java

A Java port of [json-repair](https://github.com/mangiucugna/json_repair) — repairs malformed JSON from LLMs, APIs, logs, and user input.

- Fixes missing quotes, commas, brackets, comments, stray prose, and truncated values
- Drop-in fallback for `ObjectMapper.readValue()` / standard JSON parsing
- Schema-guided repairs with JSON Schema validation
- CLI interface for file/stream processing

## Features

| Repair | Examples handled |
|--------|-----------------|
| Missing quotes | `{key: "value"}` → `{"key": "value"}` |
| Single quotes | `{'key': 'value'}` → `{"key": "value"}` |
| Missing closing brackets | `{"key": "value"` → `{"key": "value"}` |
| Trailing commas | `[1, 2, 3,]` → `[1, 2, 3]` |
| Missing colons | `{"key" "value"}` → `{"key": "value"}` |
| Comments | `#`, `//`, `/* */` stripped |
| Truncated JSON | `{"key": "value` → `{"key": "value"}` |
| Unquoted booleans/null | `{key: true, other: null}` |
| Code fences | `\```json\n{...}\n\```` unwrapped |
| Streaming stability | Deterministic state for streaming partial JSON |
| Schema-guided repair | Fill defaults, coerce types, drop invalid items |

## Usage

### Maven

```xml
<dependency>
    <groupId>com.jsonrepair</groupId>
    <artifactId>json-repair-java</artifactId>
    <version>1.0.0</version>
</dependency>
```

Build from source:

```bash
git clone <repo-url>
cd json-repair-java
mvn package
```

### Basic repair

```java
import com.jsonrepair.JsonRepair;

// Repair and get JSON string
String result = (String) JsonRepair.repairJson("{\"key\": \"value\"", false, false, false, false, false);

// Repair and get decoded objects
Map<?, ?> obj = (Map<?, ?>) JsonRepair.repairJson("{'key': 'value'}", true, false, false, false, false);

// Drop-in replacement for json.loads()
Map<?, ?> obj = (Map<?, ?>) JsonRepair.loads("{key: 'value'}");
```

### Repair from file

```java
Object result = JsonRepair.fromFile("broken.json");
```

### Strict mode

```java
// Throws IllegalArgumentException on structural issues
JsonRepair.repairJson(badJson, true, false, false, false, true);
```

### Schema-guided repair

```java
Map<String, Object> schema = Map.of(
    "type", "object",
    "properties", Map.of("value", Map.of("type", "integer")),
    "required", List.of("value")
);

// Coerces "1" → 1, fills missing required fields
Map<?, ?> result = (Map<?, ?>) JsonRepair.repairJson(
    "{\"value\": \"1\"}", true, false, false, false, false, schema, "standard"
);
```

### Logging

```java
@SuppressWarnings("unchecked")
List<Object> result = (List<Object>) JsonRepair.repairJson(json, true, false, true, false, false);
Map<?, ?> repaired = (Map<?, ?>) result.get(0);
List<Map<String, String>> log = (List<Map<String, String>>) result.get(1);
```

### Streaming stability

```java
Object result = JsonRepair.repairJson(streamPartialJson, true, false, false, true, false);
```

### JSON output formatting

```java
String json = JsonRepair.toJsonString(obj, false, 2); // pretty print with 2-space indent
String ascii = JsonRepair.toJsonString(obj, true, 0);  // escape non-ASCII chars
```

## CLI

```bash
java -jar json-repair-java.jar [filename] [options]

Options:
  -i, --inline            Replace file inline
  -o, --output FILE       Write output to FILE
  --ensure_ascii          Escape non-ASCII characters
  --indent N              Indent spaces (default: 2)
  --skip-json-loads       Skip initial validation
  --schema FILE           JSON Schema file for guided repair
  --strict                Raise on structural issues instead of repairing
  --schema-repair-mode MODE  standard (default) or salvage
```

Read from stdin:

```bash
echo '{"key": "value"' | java -jar json-repair-java.jar
```

## How it works

The parser follows the JSON BNF definition and applies heuristics when malformed constructs are encountered:

- **Missing brackets**: Detects unclosed objects/arrays at EOF and appends closing delimiters
- **Missing quotes**: Unquoted keys/values that look like strings (non-numeric, not true/false/null) are auto-quoted
- **Misplaced quotes**: Uses contextual analysis (what the parser expects next: key, value, or separator) to decide whether a quote character is a delimiter or a literal
- **Comments**: `#`, `//`, and `/* */` are stripped during tokenization
- **Trailing commas**: Skipped before closing delimiters
- **Code fences**: Leading `\```json` and trailing `\```` markers removed
- **Truncation**: Incomplete strings at EOF are closed; incomplete containers are terminated

## License

Apache 2.0

This is a Java port of the Python [json-repair](https://github.com/mangiucugna/json_repair) library by Stefano Baccianella.
