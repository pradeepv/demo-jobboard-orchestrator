package dev.demo.jobboard.orchestrator.controller;

import dev.demo.jobboard.orchestrator.mcp.McpClient;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Lazy;
import dev.demo.jobboard.orchestrator.sse.SseEventBus;
import dev.demo.jobboard.orchestrator.workflow.AnalysisWorkflow;
import dev.demo.jobboard.orchestrator.workflow.model.AnalysisRequest;
import io.temporal.client.WorkflowClient;
import io.temporal.client.WorkflowOptions;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import dev.demo.jobboard.orchestrator.config.TemporalConfig;

@RestController
@RequestMapping("/api/analysis")
public class AnalysisController {

    private static final Logger log = LoggerFactory.getLogger(AnalysisController.class);

    private final WorkflowClient workflowClient;
    private final McpClient mcp;
    private final SseEventBus bus;

    public AnalysisController(WorkflowClient workflowClient, @Qualifier("mcpClient") @Lazy McpClient mcp, @Lazy SseEventBus bus) {
        this.workflowClient = workflowClient;
        this.mcp = mcp;
        this.bus = bus;
    }

    @PostMapping("/url")
    public ResponseEntity<Map<String, String>> analyzeUrl(@RequestBody Map<String, String> payload) {
        String jobUrl = payload.get("jobUrl");
        if (jobUrl == null || jobUrl.isBlank()) {
            throw new IllegalArgumentException("jobUrl is required");
        }

        String uuid = UUID.randomUUID().toString();
        String requestId = "analysis-" + uuid;
        log.info("[AnalysisController] Starting URL analysis requestId={} url={}", requestId, jobUrl);

        AnalysisRequest analysisRequest = new AnalysisRequest();
        analysisRequest.setRequestId(requestId);
        analysisRequest.setJobIds(List.of(jobUrl)); // The workflow expects a list

        WorkflowOptions options = WorkflowOptions.newBuilder()
                .setTaskQueue(TemporalConfig.JOB_BOARD_TASK_QUEUE)
                .setWorkflowId(requestId)
                .build();

        AnalysisWorkflow workflow = workflowClient.newWorkflowStub(AnalysisWorkflow.class, options);
        WorkflowClient.start(workflow::start, analysisRequest);

        // Fire-and-forget: perform MCP parse and publish minimal jobDetails to SSE channel
        new Thread(() -> {
            String channel = dev.demo.jobboard.orchestrator.util.Channels.forRequest(requestId);
            try {
                var parsed = mcp.parseJobUrl(jobUrl);

                // Safely extract fields from ParsedJobDetails without assuming getter names
                String urlVal = safeExtract(parsed, "Url");
                String titleVal = safeExtract(parsed, "Title");
                String companyVal = safeExtract(parsed, "Company");
                String locationVal = safeExtract(parsed, "Location");
                String descriptionVal = safeExtract(parsed, "Description");
                if (descriptionVal == null || descriptionVal.isBlank()) {
                    String snippetVal = safeExtract(parsed, "Snippet");
                    descriptionVal = snippetVal == null ? "" : snippetVal;
                }

                String preview = descriptionVal.length() > 120 ? descriptionVal.substring(0, 120) + "..." : descriptionVal;
                log.info("[AnalysisController] [{}] parsed ok channel={} title='{}' company='{}' url='{}' desc.len={} preview='{}'",
                        requestId, channel, titleVal, companyVal, urlVal,
                        descriptionVal == null ? 0 : descriptionVal.length(), preview);

                Map<String, Object> jobDetails = Map.of(
                        "url", urlVal,
                        "title", titleVal,
                        "company", companyVal,
                        "location", locationVal,
                        "description", descriptionVal
                );
                log.info("[AnalysisController] [{}] publishing parsingComplete on {}", requestId, channel);
                bus.publish(channel, "analysis", Map.of(
                        "kind", "parsingComplete",
                        "stage", "parsed",
                        "jobDetails", jobDetails
                ));

                // TEMP: Emit a stub AI analysis result so UI can render the AI section.
                // Replace this block with a real analysis call via activities/service when ready.
                Map<String, Object> aiResults = Map.of(
                        "companyInfo", companyVal != null ? (companyVal + " — AI summary placeholder") : "AI summary placeholder",
                        "salaryRange", "Unknown",
                        "roleDescription", titleVal != null ? ("Role: " + titleVal) : "Role description unavailable",
                        "requirements", List.of(),
                        "techStack", List.of(),
                        "leadershipRole", false,
                        "softSkills", List.of("Communication", "Problem-solving"),
                        "experienceLevel", "Unknown"
                );
                log.info("[AnalysisController] [{}] publishing aiAnalysisComplete on {}", requestId, channel);
                bus.publish(channel, "analysis", Map.of(
                        "kind", "aiAnalysisComplete",
                        "stage", "analysis",
                        "aiResults", aiResults
                ));
                log.info("[AnalysisController] [{}] publishing analysisComplete on {}", requestId, channel);
                bus.publish(channel, "analysis", Map.of(
                        "kind", "analysisComplete",
                        "stage", "complete"
                ));
                log.info("[AnalysisController] [{}] completing channel {}", requestId, channel);
                bus.complete(channel, requestId);
            } catch (Exception ex) {
                log.warn("[AnalysisController] Analysis parse failed for {}: {}", requestId, ex.toString());
                bus.publish(channel, "analysis", Map.of(
                        "kind", "analysisError",
                        "message", "Failed to parse job URL"
                ));
                bus.complete(channel, requestId);
            }
        }, "analysis-parse-" + requestId).start();

        String sseUrl = "/api/stream/analysis/" + requestId;
        log.info("[AnalysisController] Responding with sseUrl={} requestId={}", sseUrl, requestId);
        return ResponseEntity.ok(Map.of("requestId", requestId, "sseUrl", sseUrl));
    }

    // Try getter first (getX), then public field (x or X), else null
    private static String safeExtract(Object obj, String propCamel) {
        try {
            var m = obj.getClass().getMethod("get" + propCamel);
            Object v = m.invoke(obj);
            return v == null ? null : String.valueOf(v);
        } catch (Exception ignore) {}
        try {
            String lower = Character.toLowerCase(propCamel.charAt(0)) + propCamel.substring(1);
            var f = obj.getClass().getDeclaredField(lower);
            f.setAccessible(true);
            Object v = f.get(obj);
            return v == null ? null : String.valueOf(v);
        } catch (Exception ignore) {}
        try {
            var f2 = obj.getClass().getDeclaredField(propCamel);
            f2.setAccessible(true);
            Object v = f2.get(obj);
            return v == null ? null : String.valueOf(v);
        } catch (Exception ignore) {}
        return null;
    }
}
