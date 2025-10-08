package dev.demo.jobboard.orchestrator.mcp;

import java.net.URI;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import dev.demo.jobboard.orchestrator.activity.AnalysisActivities;
import dev.demo.jobboard.orchestrator.dto.JobPosting;

public class McpClientStub implements McpClient {

    @Override
    public void executeSearch(String requestId, String source, String query, int maxPages, int perSourceLimit) {
        // Stub implementation - in real implementation this would stream results through the event bus
        // For now, we'll just simulate a delay to represent the search process
        try {
            Thread.sleep(1000); // Simulate processing time
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    @Override
    public McpPage fetchPage(String requestId, String source, String query, int page, int pageSize) {
        int maxPages = 5;
        if (page > maxPages) {
            return new McpPage(List.of(), false);
        }
        int count = page == maxPages ? Math.max(1, pageSize / 2) : pageSize;
        List<JobPosting> list = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            String id = UUID.randomUUID().toString();
            list.add(new JobPosting(
                    id,
                    "Software Engineer " + (i + 1) + " [" + query + "]",
                    "Acme Corp",
                    "Remote",
                    "https://jobs.example.com/" + id,
                    "MCP-STUB",
                    Instant.now(),
                    "Great role working on " + query
            ));
        }
        boolean hasMore = page < maxPages;
        try { Thread.sleep(300); } catch (InterruptedException ignored) {}
        return new McpPage(list, hasMore);
    }

    @Override
    public AnalysisActivities.ParsedJobDetails parseJobUrl(String url) {
        // Synthetic parsing mirroring Python main.py --mode parse
        try {
            URI uri = URI.create(url);
            String host = uri.getHost() == null ? "" : uri.getHost();
            return new AnalysisActivities.ParsedJobDetails(
                    url,
                    host,
                    "Mock Job Title",
                    "Mock Company",
                    "Mock Location",
                    "$100,000",
                    "Mock Team",
                    "This is a mock job description from the stub.",
                    new String[]{"Requirement 1", "Requirement 2"},
                    new String[]{"Java", "Spring"}
            );
        } catch (Exception e) {
            return new AnalysisActivities.ParsedJobDetails(url, "error", "Error parsing URL", null, null, null, null, e.getMessage(), null, null);
        }
    }
}