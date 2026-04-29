package com.jsonrepair;

import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import java.io.*;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/**
 * Main facade for JSON repair functionality.
 * Mirrors json_repair.py in the Python json_repair.
 *
 * <p>Provides {@link #repairJson(String, boolean, boolean, boolean, boolean, boolean)},
 * {@link #loads(String, boolean, boolean, boolean, boolean)},
 * {@link #load(Reader, boolean, boolean, int, boolean)}, and
 * {@link #fromFile(String)} entry points.</p>
 */
public class JsonRepair {

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    static {
        OBJECT_MAPPER.disable(SerializationFeature.INDENT_OUTPUT);
    }

    // ==================== repairJson ====================

    /**
     * Given a JSON-formatted string, try to decode it and, if it fails, fix it.
     *
     * @param jsonStr        the JSON string to repair
     * @param returnObjects  if true, return the decoded data structure instead of JSON string
     * @param skipJsonLoads  if true, skip initial json.loads() validation
     * @param logging        if true, return a pair of (repaired_json, repair_log)
     * @param streamStable   if true, keep repair results stable for streaming JSON
     * @param strict         if true, surface structural problems as errors instead of repairing
     * @return the repaired JSON, as a string or object, optionally paired with a repair log
     */
    public static Object repairJson(
            String jsonStr,
            boolean returnObjects,
            boolean skipJsonLoads,
            boolean logging,
            boolean streamStable,
            boolean strict) {

        return repairJson(jsonStr, returnObjects, skipJsonLoads, logging,
                streamStable, strict, null, "standard");
    }

    @SuppressWarnings("unchecked")
    public static Object repairJson(
            String jsonStr,
            boolean returnObjects,
            boolean skipJsonLoads,
            boolean logging,
            boolean streamStable,
            boolean strict,
            Object schema,
            String schemaRepairMode) {

        schemaRepairMode = SchemaRepair.normalizeSchemaRepairMode(schemaRepairMode);
        if (schema == null && "salvage".equals(schemaRepairMode)) {
            throw new IllegalArgumentException("schema_repair_mode='salvage' requires schema.");
        }
        if (schema != null && strict) {
            throw new IllegalArgumentException("schema and strict cannot be used together.");
        }

        // Convert schema: Boolean.TRUE means pass-through (no repairer needed)
        boolean hasSchema = false;
        Map<String, Object> schemaObj = null;
        if (schema instanceof Map) {
            hasSchema = true;
            schemaObj = (Map<String, Object>) schema;
        } else if (schema == Boolean.FALSE) {
            throw new IllegalArgumentException("Schema does not allow any values.");
        }
        // Boolean.TRUE or null → no schema repair

        // Add early empty-input guard before any processing
        if (jsonStr == null || jsonStr.trim().isEmpty()) {
            return "";
        }

        JsonParser parser = null;
        List<Map<String, String>> repairLog = new ArrayList<>();
        if (logging) {
            parser = new JsonParser(jsonStr, true, streamStable, strict);
            repairLog = parser.getLogger();
        }

        SchemaRepair repairer = hasSchema ? new SchemaRepair(schemaObj, logging ? repairLog : null, schemaRepairMode) : null;

        // Fast path for valid JSON
        Object parsedJson = null;
        boolean isValidJson = false;

        if (!skipJsonLoads && !strict) {
            try {
                parsedJson = OBJECT_MAPPER.readValue(jsonStr, Object.class);
                if (repairer != null) {
                    try {
                        // Always apply schema repair to fill defaults, even if the JSON is valid
                        Object repairedValue = repairer.repairValue(parsedJson, schemaObj, "$");
                        if (repairer.isValid(repairedValue, schemaObj)) {
                            parsedJson = repairedValue;
                            isValidJson = true;
                        }
                    } catch (IllegalArgumentException ignored) {}
                } else {
                    isValidJson = true;
                }
            } catch (Exception ignored) {}
        }

        if (!isValidJson) {
            if (parser == null) {
                parser = new JsonParser(jsonStr, logging, streamStable, strict);
                if (logging) {
                    repairLog = parser.getLogger();
                }
            }
            try {
                if (repairer != null) {
                    parsedJson = parser.parseWithSchema(repairer, schemaObj);
                    repairer.validate(parsedJson, schemaObj);
                } else {
                    parsedJson = parser.parse();
                }
            } catch (StackOverflowError e) {
                throw new IllegalArgumentException("Input nesting exceeds the supported parser recursion depth.");
            }
        }

        if (logging) {
            return Arrays.asList(parsedJson, repairLog);
        }
        if (returnObjects) {
            return parsedJson;
        }
        if (parsedJson == null) {
            return "null";
        }
        try {
            return OBJECT_MAPPER.writeValueAsString(parsedJson);
        } catch (JsonProcessingException e) {
            return parsedJson.toString();
        }
    }

    /**
     * Like {@code json.loads()} but fixes the JSON in the process.
     */
    public static Object loads(String jsonStr) {
        return loads(jsonStr, false, false, false, false);
    }

    /**
     * Full signature for {@code loads}.
     */
    public static Object loads(
            String jsonStr,
            boolean skipJsonLoads,
            boolean logging,
            boolean streamStable,
            boolean strict) {
        return repairJson(jsonStr, true, skipJsonLoads, logging, streamStable, strict);
    }

    /**
     * Like {@code json.load()} but fixes the JSON in the process.
     */
    public static Object load(Reader reader) throws IOException {
        return load(reader, false, false, 0, false);
    }

    /**
     * Full signature for {@code load}.
     */
    public static Object load(
            Reader reader,
            boolean skipJsonLoads,
            boolean logging,
            int chunkLength,
            boolean strict) throws IOException {
        StringBuilder sb = new StringBuilder();
        char[] buf = new char[chunkLength > 0 ? chunkLength : 8192];
        int n;
        while ((n = reader.read(buf)) != -1) {
            sb.append(buf, 0, n);
        }
        return repairJson(sb.toString(), true, skipJsonLoads, logging, false, strict);
    }

    /**
     * Load a JSON file and repair it.
     */
    public static Object fromFile(String filename) throws IOException {
        return fromFile(filename, false, false, 0, false);
    }

    /**
     * Full signature for {@code fromFile}.
     */
    public static Object fromFile(
            String filename,
            boolean skipJsonLoads,
            boolean logging,
            int chunkLength,
            boolean strict) throws IOException {
        String content = Files.readString(Path.of(filename));
        return repairJson(content, true, skipJsonLoads, logging, false, strict);
    }

    /**
     * Load a JSON file and repair it (Path overload).
     */
    public static Object fromFile(Path path) throws IOException {
        return fromFile(path.toString());
    }

    // ==================== JSON output with ensureAscii ====================

    /**
     * Serialize a JSON value to string with the given options.
     */
    public static String toJsonString(Object value, boolean ensureAscii, int indent) {
        try {
            StringWriter sw = new StringWriter();
            JsonGenerator generator = OBJECT_MAPPER.getFactory().createGenerator(sw);
            if (indent > 0) {
                generator.useDefaultPrettyPrinter();
            }
            if (ensureAscii) {
                generator.enable(JsonGenerator.Feature.ESCAPE_NON_ASCII);
            }
            generator.setCodec(OBJECT_MAPPER);
            generator.writeObject(value);
            generator.close();
            return sw.toString();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    // ==================== Main (CLI) ====================

    /**
     * Command-line interface for repairing JSON files.
     * Usage: java -jar json-repair-java.jar [filename] [options]
     */
    public static void main(String[] args) {
        int exitCode = cli(args);
        System.exit(exitCode);
    }

    /**
     * CLI logic, separated for testability.
     */
    static int cli(String[] args) {
        // Parse command line arguments manually (no external CLI parser dependency)
        String filename = null;
        boolean inline = false;
        String output = null;
        boolean ensureAscii = false;
        int indent = 2;
        boolean skipJsonLoads = false;
        String schemaPath = null;
        boolean strict = false;
        String schemaRepairMode = "standard";

        int i = 0;
        while (i < args.length) {
            switch (args[i]) {
                case "-i", "--inline" -> inline = true;
                case "-o", "--output" -> {
                    i++;
                    if (i < args.length) output = args[i];
                }
                case "--ensure_ascii" -> ensureAscii = true;
                case "--indent" -> {
                    i++;
                    if (i < args.length) indent = Integer.parseInt(args[i]);
                }
                case "--skip-json-loads" -> skipJsonLoads = true;
                case "--schema" -> {
                    i++;
                    if (i < args.length) schemaPath = args[i];
                }
                case "--strict" -> strict = true;
                case "--schema-repair-mode" -> {
                    i++;
                    if (i < args.length) schemaRepairMode = args[i];
                }
                default -> {
                    if (filename == null && !args[i].startsWith("-")) {
                        filename = args[i];
                    }
                }
            }
            i++;
        }

        if (inline && filename == null) {
            System.err.println("Error: Inline mode requires a filename");
            return 1;
        }
        if (inline && output != null) {
            System.err.println("Error: You cannot pass both --inline and --output");
            return 1;
        }
        if (strict && schemaPath != null) {
            System.err.println("Error: --strict cannot be used with --schema");
            return 1;
        }
        if ("salvage".equals(schemaRepairMode) && schemaPath == null) {
            System.err.println("Error: --schema-repair-mode salvage requires --schema");
            return 1;
        }

        try {
            Map<String, Object> schema = null;
            if (schemaPath != null) {
                String schemaContent = Files.readString(Path.of(schemaPath));
                schema = OBJECT_MAPPER.readValue(schemaContent, Map.class);
            }

            Object result;
            if (filename != null) {
                result = fromFile(filename, skipJsonLoads, false, 0, strict);
            } else {
                BufferedReader reader = new BufferedReader(new InputStreamReader(System.in));
                StringBuilder sb = new StringBuilder();
                String line;
                while ((line = reader.readLine()) != null) {
                    sb.append(line).append("\n");
                }
                result = loads(sb.toString(), skipJsonLoads, false, false, strict);
            }

            String jsonOutput = toJsonString(result, ensureAscii, indent);

            if (inline || output != null) {
                Path targetPath = Path.of(output != null ? output : filename);
                Files.writeString(targetPath, jsonOutput);
            } else {
                System.out.println(jsonOutput);
            }
        } catch (Exception e) {
            System.err.println("Error: " + e.getMessage());
            return 1;
        }

        return 0;
    }
}
