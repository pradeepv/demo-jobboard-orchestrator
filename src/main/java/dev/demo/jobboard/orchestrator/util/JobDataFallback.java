package dev.demo.jobboard.orchestrator.util;

import java.net.URI;
import java.net.URISyntaxException;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.Arrays;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.util.StringUtils;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import dev.demo.jobboard.orchestrator.dto.JobPosting;

/**
 * Utility class for handling incomplete or messy job data with intelligent fallbacks.
 * Provides robust data sanitization and career page detection.
 */
public class JobDataFallback {

    private static final ObjectMapper mapper = new ObjectMapper();
    private static final Map<String, String> COMPANY_CACHE = new ConcurrentHashMap<>();

    /**
     * Create a JobPosting from raw JSON data with intelligent fallbacks.
     */
    public static JobPosting sanitizeJobData(JsonNode rawData) {
        JobPosting job = new JobPosting();

        // Generate stable ID
        job.setId(generateId(rawData));

        // Extract title with fallbacks
        job.setTitle(extractTitle(rawData));

        // Extract company with domain fallback
        job.setCompany(extractCompany(rawData));

        // Extract other fields with fallbacks
        job.setLocation(extractLocation(rawData));
        job.setUrl(extractUrl(rawData));
        job.setSource(extractSource(rawData));
        job.setPostedAt(extractPostedAt(rawData));
        job.setSnippet(extractSnippet(rawData));
        job.setDescription(extractDescription(rawData));

        return job;
    }

    /**
     * Create a JobPosting from a Map with fallbacks.
     */
    public static JobPosting sanitizeJobData(Map<String, Object> rawData) {
        JsonNode node = mapper.valueToTree(rawData);
        return sanitizeJobData(node);
    }

    private static String generateId(JsonNode rawData) {
        // Try URL-based ID first
        String url = extractUrl(rawData);
        if (StringUtils.hasText(url)) {
            return "job_" + Math.abs(url.hashCode());
        }

        // Fall back to title+company combination
        String title = extractTitle(rawData);
        String company = extractCompany(rawData);
        if (StringUtils.hasText(title) && StringUtils.hasText(company)) {
            String combined = title + "|" + company;
            return "job_" + Math.abs(combined.hashCode());
        }

        // Last resort: timestamp hash
        return "job_" + Math.abs((rawData.toString() + System.currentTimeMillis()).hashCode());
    }

    private static String extractTitle(JsonNode rawData) {
        String[] fieldNames = {"title", "role", "position", "job_title"};

        for (String field : fieldNames) {
            JsonNode node = rawData.path(field);
            if (node.isTextual() && StringUtils.hasText(node.asText())) {
                return sanitizeTitle(node.asText());
            }
        }

        return "Job Posting";
    }

    private static String extractCompany(JsonNode rawData) {
        // Direct company fields
        String[] companyFields = {"company", "organization", "org", "employer"};

        for (String field : companyFields) {
            JsonNode node = rawData.path(field);
            if (node.isTextual() && StringUtils.hasText(node.asText())) {
                return node.asText();
            }
        }

        // Extract from URL as fallback
        String url = extractUrl(rawData);
        if (StringUtils.hasText(url)) {
            String domainCompany = COMPANY_CACHE.computeIfAbsent(url, JobDataFallback::extractCompanyFromUrl);
            if (StringUtils.hasText(domainCompany)) {
                return domainCompany;
            }
        }

        return "Unknown Company";
    }

    private static String extractLocation(JsonNode rawData) {
        String[] locationFields = {"location", "city", "state", "country"};

        for (String field : locationFields) {
            JsonNode node = rawData.path(field);
            if (node.isTextual() && StringUtils.hasText(node.asText())) {
                return node.asText();
            }
        }

        return "Unknown";
    }

    private static String extractUrl(JsonNode rawData) {
        String[] urlFields = {"url", "link", "href", "apply_url"};

        for (String field : urlFields) {
            JsonNode node = rawData.path(field);
            if (node.isTextual() && StringUtils.hasText(node.asText())) {
                return node.asText();
            }
        }

        return "";
    }

    private static String extractSource(JsonNode rawData) {
        String[] sourceFields = {"source", "platform", "site", "source_key"};

        for (String field : sourceFields) {
            JsonNode node = rawData.path(field);
            if (node.isTextual() && StringUtils.hasText(node.asText())) {
                return node.asText();
            }
        }

        // Extract from URL as fallback
        String url = extractUrl(rawData);
        if (StringUtils.hasText(url)) {
            try {
                URI uri = new URI(url);
                String host = uri.getHost();
                if (host != null) {
                    return host.replace("www.", "");
                }
            } catch (URISyntaxException e) {
                // Ignore and continue
            }
        }

        return "Unknown";
    }

    private static Instant extractPostedAt(JsonNode rawData) {
        String[] dateFields = {"posted_at", "createdAt", "date", "timestamp", "posted_date"};

        for (String field : dateFields) {
            JsonNode node = rawData.path(field);
            if (node.isTextual() && StringUtils.hasText(node.asText())) {
                try {
                    return DateTimeFormatter.ISO_INSTANT.parse(node.asText(), Instant::from);
                } catch (DateTimeParseException e) {
                    // Try other common formats
                    try {
                        return Instant.parse(node.asText());
                    } catch (Exception ex) {
                        // Continue to next field
                    }
                }
            }
        }

        return null;
    }

    private static String extractSnippet(JsonNode rawData) {
        String[] snippetFields = {"snippet", "description", "summary", "content"};

        for (String field : snippetFields) {
            JsonNode node = rawData.path(field);
            if (node.isTextual() && StringUtils.hasText(node.asText())) {
                String text = node.asText();
                // Truncate to reasonable snippet length
                if (text.length() > 200) {
                    return text.substring(0, 197) + "...";
                }
                return text;
            }
        }

        return null;
    }

    private static String extractDescription(JsonNode rawData) {
        String[] descriptionFields = {"description", "content", "full_description", "job_description", "details"};

        for (String field : descriptionFields) {
            JsonNode node = rawData.path(field);
            if (node.isTextual() && StringUtils.hasText(node.asText())) {
                return node.asText(); // Return full text without truncation
            }
        }

        return null;
    }

    private static String sanitizeTitle(String title) {
        if (!StringUtils.hasText(title)) {
            return "Job Posting";
        }

        // Remove common prefixes/suffixes
        String cleaned = title.replaceAll("(?i)^(job|position|role):\\s*", "");
        cleaned = cleaned.replaceAll("(?i)\\s+(job|position|role)$", "");

        // Capitalize properly (simple implementation)
        cleaned = Arrays.stream(cleaned.split("\\s+"))
                .map(word -> word.isEmpty() ? "" :
                     Character.toUpperCase(word.charAt(0)) + word.substring(1).toLowerCase())
                .reduce("", (a, b) -> a.isEmpty() ? b : a + " " + b);

        return StringUtils.hasText(cleaned) ? cleaned : "Job Posting";
    }

    private static String extractCompanyFromUrl(String url) {
        try {
            URI uri = new URI(url);
            String domain = uri.getHost();
            if (domain != null) {
                // Remove www. and extract main domain part
                domain = domain.replace("www.", "");
                String[] parts = domain.split("\\.");
                if (parts.length >= 2) {
                    return parts[parts.length - 2];
                }
                return domain;
            }
        } catch (URISyntaxException e) {
            // Ignore and return empty
        }
        return "";
    }

    /**
     * Assess the quality/completeness of job data.
     */
    public static DataQuality assessDataQuality(JsonNode rawData) {
        boolean hasCritical = hasAnyField(rawData, "title");
        boolean hasImportant = hasAnyField(rawData, "company", "url", "source");
        boolean hasOptional = hasAnyField(rawData, "location", "description", "salary");

        if (hasCritical && hasImportant && hasOptional) {
            return DataQuality.COMPLETE;
        } else if (hasCritical && hasImportant) {
            return DataQuality.PARTIAL;
        } else if (hasCritical) {
            return DataQuality.MINIMAL;
        } else {
            return DataQuality.INVALID;
        }
    }

    private static boolean hasAnyField(JsonNode data, String... fieldNames) {
        for (String field : fieldNames) {
            JsonNode node = data.path(field);
            if (!node.isMissingNode() && !node.isNull()) {
                if (node.isTextual() && StringUtils.hasText(node.asText())) {
                    return true;
                } else if (!node.isTextual()) {
                    return true; // Non-textual field exists
                }
            }
        }
        return false;
    }

    /**
     * Detect if URL points to careers page rather than specific job.
     */
    public static boolean isCareerPage(String url) {
        if (!StringUtils.hasText(url)) {
            return false;
        }

        String urlLower = url.toLowerCase();

        // URL patterns indicating career pages
        String[] careerPatterns = {
            "/careers?", "/jobs?", "/positions?", "/opportunities?",
            "/join-us", "/work-with-us", "/hiring"
        };

        for (String pattern : careerPatterns) {
            if (urlLower.matches(".*" + pattern.replace("?", "\\?") + ".*")) {
                return true;
            }
        }

        return false;
    }

    public enum DataQuality {
        COMPLETE, PARTIAL, MINIMAL, INVALID
    }
}
