package dev.demo.jobboard.orchestrator.util;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Utility class for sanitizing and fixing malformed JSON responses from AI services.
 * Addresses common issues like unquoted strings, missing commas, and malformed arrays.
 */
public class JsonSanitizer {

    private static final Logger log = LoggerFactory.getLogger(JsonSanitizer.class);
    private static final ObjectMapper mapper = new ObjectMapper();

    /**
     * Sanitizes and fixes malformed JSON from AI responses.
     * Handles common issues like unquoted strings and malformed arrays.
     */
    public static String sanitizeJson(String jsonInput) {
        if (jsonInput == null || jsonInput.trim().isEmpty()) {
            log.warn("Empty or null JSON input provided");
            return "{}";
        }

        try {
            // First, try to parse as-is
            mapper.readTree(jsonInput);
            log.debug("JSON is valid, no sanitization needed");
            return jsonInput.trim();
        } catch (JsonProcessingException e) {
            log.warn("Invalid JSON detected, attempting sanitization: {}", e.getMessage());
        }

        String sanitized = jsonInput.trim();

        // Remove code block markers
        sanitized = removeCodeBlocks(sanitized);

        // Fix common JSON formatting issues
        sanitized = fixUnquotedStrings(sanitized);
        sanitized = fixMalformedArrays(sanitized);
        sanitized = fixMissingCommas(sanitized);
        sanitized = fixTrailingCommas(sanitized);
        sanitized = escapeUnescapedQuotes(sanitized);

        // Validate the fixed JSON
        try {
            mapper.readTree(sanitized);
            log.debug("JSON successfully sanitized and validated");
            return sanitized;
        } catch (JsonProcessingException e) {
            log.error("Failed to sanitize JSON, returning safe fallback: {}", e.getMessage());
            return createSafeFallbackJson();
        }
    }

    /**
     * Removes code block markers like ```json ... ```
     */
    private static String removeCodeBlocks(String input) {
        String cleaned = input;

        // Remove ```json and ``` markers
        cleaned = cleaned.replaceAll("```json\\s*", "");
        cleaned = cleaned.replaceAll("```\\s*$", "");

        // Remove other code block patterns
        cleaned = cleaned.replaceAll("^[^{]*\\{", "{");
        cleaned = cleaned.replaceAll("\\}[^}]*$", "}");

        return cleaned.trim();
    }

    /**
     * Fixes unquoted strings in JSON by adding proper quotes.
     * This is the main issue causing "Unrecognized token" errors.
     */
    private static String fixUnquotedStrings(String input) {
        String fixed = input;

        // Fix specific problematic patterns
        // Pattern 1: [Technical development, System design] -> ["Technical development", "System design"]
        fixed = fixArrayField(fixed, "roleDuties");
        fixed = fixArrayField(fixed, "requirements");
        fixed = fixArrayField(fixed, "techStack");

        return fixed;
    }

    /**
     * Fixes malformed arrays with missing quotes around elements
     */
    private static String fixMalformedArrays(String input) {
        String fixed = input;

        // Fix roleDuties array
        fixed = fixArrayField(fixed, "roleDuties");
        fixed = fixArrayField(fixed, "requirements");
        fixed = fixArrayField(fixed, "techStack");

        return fixed;
    }

    /**
     * Fixes a specific array field by ensuring all elements are properly quoted
     */
    private static String fixArrayField(String input, String fieldName) {
        try {
            // Find the array field pattern
            String pattern = "\"" + fieldName + "\"\\s*:\\s*\\[([^\\]]*?)\\]";
            java.util.regex.Pattern p = java.util.regex.Pattern.compile(pattern);
            java.util.regex.Matcher m = p.matcher(input);

            if (m.find()) {
                String content = m.group(1).trim();
                String quotedArray = quoteArrayElements(content);
                return m.replaceFirst("\"" + fieldName + "\": " + quotedArray);
            }
        } catch (Exception e) {
            log.debug("Could not fix array field: " + fieldName, e);
        }
        return input;
    }

    /**
     * Helper method to quote array elements
     */
    private static String quoteArrayElements(String content) {
        if (content.isEmpty()) return "[]";

        String[] elements = content.split("\\s*,\\s*");
        StringBuilder result = new StringBuilder("[");
        for (int i = 0; i < elements.length; i++) {
            if (i > 0) result.append(", ");
            String element = elements[i].trim();
            if (!element.isEmpty()) {
                result.append("\"").append(element.replace("\"", "\\\"")).append("\"");
            }
        }
        result.append("]");
        return result.toString();
    }

    /**
     * Fixes missing commas between JSON object properties
     */
    private static String fixMissingCommas(String input) {
        String fixed = input;

        // Add missing commas between object properties
        // Pattern: "key": "value"}" -> "key": "value","
        fixed = fixed.replaceAll("(\"[^\"]*\"\\s*:\\s*\"[^\"]*\")\\s*}", "$1, }");

        // Pattern: "key": "value""nextkey" -> "key": "value", "nextkey"
        fixed = fixed.replaceAll("(\"[^\"]*\"\\s*:\\s*\"[^\"]*\")\\s*(\")", "$1, $2");

        return fixed;
    }

    /**
     * Removes trailing commas from arrays and objects
     */
    private static String fixTrailingCommas(String input) {
        String fixed = input;

        // Remove trailing commas from arrays
        fixed = fixed.replaceAll(",\\s*]", "]");

        // Remove trailing commas from objects
        fixed = fixed.replaceAll(",\\s*}", "}");

        return fixed;
    }

    /**
     * Escapes unescaped quotes within string values
     */
    private static String escapeUnescapedQuotes(String input) {
        // This is a simplified implementation - in practice, proper quote escaping
        // requires more sophisticated parsing, but this handles the most common cases

        // Don't escape quotes that are already escaped
        String fixed = input;

        // Escape quotes within string values (simplified)
        fixed = fixed.replaceAll("(?<!\\\\)\"", "\\\\\"");

        return fixed;
    }

    /**
     * Creates a safe fallback JSON when sanitization fails
     */
    private static String createSafeFallbackJson() {
        return """
        {
            "companyInfo": "Company information unavailable due to JSON parsing error",
            "salaryRange": "Not specified",
            "roleDescription": "Role description unavailable due to JSON parsing error",
            "roleDuties": ["General responsibilities"],
            "requirements": ["Basic requirements"],
            "techStack": ["Technology stack"],
            "leadershipRole": false,
            "softSkills": ["Communication", "Problem-solving"],
            "experienceLevel": "Not specified"
        }
        """;
    }

    /**
     * Attempts to extract specific values from malformed JSON as a last resort
     */
    public static JsonNode extractPartialJson(String input) {
        try {
            // Try to find JSON-like patterns in the input
            String jsonStart = "{";
            String jsonEnd = "}";

            int startIndex = input.indexOf(jsonStart);
            int endIndex = input.lastIndexOf(jsonEnd);

            if (startIndex != -1 && endIndex != -1 && endIndex > startIndex) {
                String jsonCandidate = input.substring(startIndex, endIndex + 1);
                return mapper.readTree(jsonCandidate);
            }
        } catch (Exception e) {
            log.debug("Could not extract partial JSON from input", e);
        }

        // Return empty object as fallback
        try {
            return mapper.readTree("{}");
        } catch (JsonProcessingException e) {
            // This should never happen
            return mapper.createObjectNode();
        }
    }
}