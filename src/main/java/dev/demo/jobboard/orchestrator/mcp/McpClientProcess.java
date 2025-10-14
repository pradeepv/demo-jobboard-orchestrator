package dev.demo.jobboard.orchestrator.mcp;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import dev.demo.jobboard.orchestrator.activity.AnalysisActivities;
import dev.demo.jobboard.orchestrator.config.McpConfig;
import dev.demo.jobboard.orchestrator.sse.SseEventBus;

@Component
public class McpClientProcess implements McpClient {

  private static final Logger log = LoggerFactory.getLogger(
    McpClientProcess.class
  );
  private final McpConfig cfg;
  private final ObjectMapper mapper = new ObjectMapper();
  private final SseEventBus sseEventBus; // Direct access to existing event bus
  private final ConcurrentMap<String, Process> processRegistry =
    new ConcurrentHashMap<>();
  private final ExecutorService processExecutor = Executors.newCachedThreadPool(
    r -> {
      Thread t = new Thread(r, "mcp-client-" + System.nanoTime());
      t.setDaemon(true);
      return t;
    }
  );

  public McpClientProcess(McpConfig cfg, SseEventBus sseEventBus) {
    this.cfg = cfg;
    this.sseEventBus = sseEventBus;
  }

  @Override
  public void executeSearch(
    String requestId,
    String source,
    String query,
    int maxPages,
    int perSourceLimit
  ) {
    // Prevent duplicate executions
    if (processRegistry.containsKey(requestId)) {
      log.warn(
        "[{}] Search already in progress for this request ID",
        requestId
      );
      return;
    }

    // Submit search execution
    processExecutor.submit(() ->
      performSearch(requestId, source, query, maxPages, perSourceLimit)
    );
  }

  private void performSearch(
    String requestId,
    String source,
    String query,
    int maxPages,
    int perSourceLimit
  ) {
    Path cwd = Path.of(cfg.getResolvedWorkingDirectory());
    String pythonPath = cfg.getFullCommand();

    List<String> cmd = new ArrayList<>();
    cmd.add(pythonPath);
    cmd.add("-u"); // Unbuffered output for real-time streaming
    cmd.add(cfg.getMainScript());
    if (StringUtils.hasText(source)) {
      cmd.add("--sources");
      cmd.add(source);
    }
    if (StringUtils.hasText(query)) {
      cmd.add("--keywords");
      cmd.add(query);
    }
    cmd.add("--max-pages");
    cmd.add(String.valueOf(maxPages));
    cmd.add("--per-source-limit");
    cmd.add(String.valueOf(perSourceLimit));
    cmd.add("--json");

    ProcessBuilder pb = new ProcessBuilder(cmd);
    pb.directory(cwd.toFile());
    pb.redirectErrorStream(false); // Keep stderr separate

    Process process = null;
    try {
      log.info("[{}] Starting MCP process", requestId);
      log.info("[{}] CMD: {}", requestId, String.join(" ", cmd));
      log.info("[{}] CWD: {}", requestId, cwd.toAbsolutePath());
      log.info("[{}] Params: source={}, keywords='{}', maxPages={}, perSourceLimit={}", requestId, source, query, maxPages, perSourceLimit);
      log.info("[{}] Python: {}", requestId, pythonPath);
      process = pb.start();
      processRegistry.put(requestId, process);

      log.info("[{}] Process started successfully", requestId);

      // Emit start event
      String channel = "req:" + requestId; // Consistent with Channels.forRequest
      sseEventBus.publish(
        channel,
        "crawlStart",
        Map.of(
          "source",
          source,
          "query",
          query,
          "maxPages",
          maxPages,
          "perSourceLimit",
          perSourceLimit,
          "timestamp",
          Instant.now().toString()
        )
      );

      // Handle stdout (JSON events from MCP)
      handleMcpOutput(requestId, process.getInputStream(), channel);

      // Handle stderr (logs from MCP)
      handleMcpError(requestId, process.getErrorStream());

      // Wait for process to complete with timeout
      boolean completed = process.waitFor(
        cfg.getTimeoutSeconds(),
        TimeUnit.SECONDS
      );
      if (!completed) {
        log.warn("[{}] MCP process timed out, forcing termination", requestId);
        process.destroyForcibly();
        sseEventBus.publish(
          channel,
          "error",
          Map.of(
            "message",
            "Search operation timed out",
            "timestamp",
            Instant.now().toString()
          )
        );
        return;
      }

      int exitCode = process.exitValue();
      log.info(
        "[{}] MCP process completed with exit code: {}",
        requestId,
        exitCode
      );
      log.info("[{}] Process alive: {}", requestId, process.isAlive());

      // Emit completion event
      sseEventBus.publish(
        channel,
        "complete",
        Map.of("exitCode", exitCode, "timestamp", Instant.now().toString())
      );
      log.info("[{}] MCP process finished. Exit code: {}", requestId, exitCode);
    } catch (Exception e) {
      log.error("[{}] MCP process failed: {}", requestId, e.getMessage(), e);
      log.error("[{}] Exception type: {}", requestId, e.getClass().getName());

      String channel = "req:" + requestId;
      sseEventBus.publish(
        channel,
        "error",
        Map.of(
          "message",
          "MCP process failed: " + e.getMessage(),
          "timestamp",
          Instant.now().toString()
        )
      );
    } finally {
      processRegistry.remove(requestId);

      if (process != null && process.isAlive()) {
        try {
          process.destroyForcibly();
        } catch (Exception ignore) {}
      }
    }
  }

  private void handleMcpOutput(
    String requestId,
    java.io.InputStream inputStream,
    String channel
  ) {
    try (
      BufferedReader reader = new BufferedReader(
        new InputStreamReader(inputStream)
      )
    ) {
      String line;
      int jobs = 0;
      int parseErrors = 0;
      int other = 0;
      while ((line = reader.readLine()) != null) {
        line = line.trim();
        if (line.isEmpty()) continue;

        try {
          JsonNode event = mapper.readTree(line);
          String eventType = event.path("type").asText("");

          // Normalize payload shapes to match SSE schema expectations
          if ("job".equals(eventType)) {
            JsonNode dataNode = event.path("data").isMissingNode() || event.path("data").isNull()
                    ? event : event.path("data");
            // Wrap job under data.job per schema
            Map<String, Object> payload = Map.of("job", mapper.convertValue(dataNode, Map.class));
            sseEventBus.publish(channel, "job", payload);
            jobs++;
            String title = dataNode.path("title").asText("");
            String src = dataNode.path("source").asText("");
            String url = dataNode.path("url").asText("");
            log.info("[{}] job: title='{}' source='{}' url='{}'", requestId, title, src, url);
          } else if ("error".equals(eventType)) {
            String message = event.path("message").asText("Error");
            String code = event.path("code").asText("UPSTREAM_ERROR");
            sseEventBus.publish(channel, "error", Map.of("code", code, "message", message));
            other++;
          } else if ("parseError".equals(eventType)) {
            sseEventBus.publish(channel, "parseError", Map.of(
                "message", event.path("error").asText("Parse error"),
                "rawLine", line
            ));
            parseErrors++;
          } else if ("source_start".equals(eventType)) {
            sseEventBus.publish(channel, "sourceStart", Map.of(
                "source", event.path("source").asText("")
            ));
            other++;
          } else if ("source_complete".equals(eventType) || "sourceComplete".equals(eventType)) {
            sseEventBus.publish(channel, "sourceComplete", Map.of(
                "source", event.path("source").asText("")
            ));
            other++;
          } else if ("complete".equals(eventType) || "allComplete".equals(eventType)) {
            sseEventBus.publish(channel, "crawlComplete", Map.of());
            // Optionally complete channel here, workflow should also complete later
            other++;
          } else {
            // Forward other events generically under data
            sseEventBus.publish(channel, eventType.isBlank() ? "message" : eventType, mapper.convertValue(event, Map.class));
            other++;
          }
        } catch (Exception e) {
          log.warn("[{}] Failed to parse MCP event: {}", requestId, line, e);
          sseEventBus.publish(
            channel,
            "parseError",
            Map.of(
              "rawLine",
              line,
              "error",
              e.getMessage(),
              "timestamp",
              Instant.now().toString()
            )
          );
          parseErrors++;
        }
      }
      log.info("[{}] MCP summary: jobs={}, parseErrors={}, otherEvents={}", requestId, jobs, parseErrors, other);
    } catch (Exception e) {
      log.warn("[{}] MCP output stream ended: {}", requestId, e.toString());
    }
  }

  private void handleMcpError(
    String requestId,
    java.io.InputStream errorStream
  ) {
    try (
      BufferedReader reader = new BufferedReader(
        new InputStreamReader(errorStream)
      )
    ) {
      String line;
      while ((line = reader.readLine()) != null) {
        log.warn("[{}] [MCP stderr] {}", requestId, line);
      }
    } catch (Exception e) {
      log.debug("[{}] MCP error stream ended: {}", requestId, e.toString());
    }
  }

  @Override
  public McpPage fetchPage(
    String requestId,
    String source,
    String query,
    int page,
    int pageSize
  ) {
    // Existing implementation for backward compatibility
    Path cwd = Path.of(cfg.getResolvedWorkingDirectory());
    Path python = Path.of(cfg.getFullCommand());

    List<String> cmd = new ArrayList<>();
    cmd.add(python.toString());
    cmd.add("-u");
    cmd.add(cfg.getMainScript());
    if (StringUtils.hasText(source)) {
      cmd.add("--sources");
      cmd.add(source);
    }
    if (StringUtils.hasText(query)) {
      cmd.add("--keywords");
      cmd.add(query);
    }
    if (page > 0) {
      cmd.add("--max-pages");
      cmd.add(String.valueOf(page));
    }
    if (pageSize > 0) {
      cmd.add("--per-source-limit");
      cmd.add(String.valueOf(pageSize));
    }
    cmd.add("--json");

    ProcessBuilder pb = new ProcessBuilder(cmd);
    pb.directory(cwd.toFile());
    pb.redirectErrorStream(false);

    try {
      Process process = pb.start();

      processRegistry.put(requestId, process);

      log.info("[{}] Exec: {} (cwd={})", requestId, String.join(" ", cmd), cwd);

      // For backward compatibility, return empty page
      // In a real implementation, you'd parse the actual MCP output
      return new McpPage(List.of(), false);
    } catch (Exception e) {
      log.error("[{}] MCP process failed: {}", requestId, e.getMessage(), e);
      e.printStackTrace();
    }
    return null;
  }

  @Override
  public AnalysisActivities.ParsedJobDetails parseJobUrl(String url) {
    log.debug("[DEBUG] McpClientProcess - Starting parse for URL: {}", url);
    List<String> cmd = new ArrayList<>();
    cmd.add(cfg.getFullCommand());
    cmd.add(cfg.getMainScript());
    cmd.add("--json");
    cmd.add("--mode");
    cmd.add("parse");
    cmd.add("--url");
    cmd.add(url);

    ProcessBuilder pb = new ProcessBuilder(cmd);
    String workDir = cfg.getResolvedWorkingDirectory();
    pb.directory(Path.of(workDir).toFile());
    pb.redirectErrorStream(true);

    Process proc = null;
    try {
      log.info("MCP parse exec: wd={} cmd={}", workDir, String.join(" ", cmd));
      proc = pb.start();

      // Make proc effectively final for lambda by assigning to a final variable
      final Process runningProc = proc;

      int timeoutSec = Math.max(5, cfg.getTimeoutSeconds());
      ExecutorService ex = Executors.newSingleThreadExecutor();
      Future<AnalysisActivities.ParsedJobDetails> future = ex.submit(() ->
        readOneJsonLine(runningProc)
      );
      try {
        AnalysisActivities.ParsedJobDetails jd = future.get(
          timeoutSec,
          TimeUnit.SECONDS
        );
        int exit = runningProc.waitFor();
        if (exit != 0) {
          log.warn("MCP parse nonzero exit={} for url={}", exit, url);
          if (jd == null) {
            throw new RuntimeException("MCP parse failed with exit " + exit);
          }
        }
        return jd;
      } catch (TimeoutException te) {
        runningProc.destroyForcibly();
        throw new RuntimeException(
          "MCP parse timeout after " + timeoutSec + "s"
        );
      } finally {
        ex.shutdownNow();
      }
    } catch (Exception e) {
      throw new RuntimeException("MCP parse failed: " + e.getMessage(), e);
    } finally {
      if (proc != null && proc.isAlive()) {
        try {
          proc.destroyForcibly();
        } catch (Exception ignore) {}
      }
    }
  }

  private AnalysisActivities.ParsedJobDetails readOneJsonLine(Process proc)
    throws Exception {
    try (
      BufferedReader br = new BufferedReader(
        new InputStreamReader(proc.getInputStream(), StandardCharsets.UTF_8)
      )
    ) {
      String line;
      while ((line = br.readLine()) != null) {
        line = line.trim();
        if (line.isEmpty()) continue;
        JsonNode node = mapper.readTree(line);
        String type = node.path("type").asText("");
        if ("parsed".equals(type) || "job".equals(type)) {
          // Use fallback utilities for robust parsing
          JsonNode jobData = node.path("data").size() > 0 ? node.path("data") : node;
          
          // Log the raw MCP response for debugging
          log.info("Raw MCP parse response: {}", mapper.writeValueAsString(jobData));
          
          dev.demo.jobboard.orchestrator.dto.JobPosting sanitized =
              dev.demo.jobboard.orchestrator.util.JobDataFallback.sanitizeJobData(jobData);
          
          // Log what was extracted
          log.info("Extracted from MCP - Title: {}, Company: {}, Description length: {}", 
              sanitized.getTitle(), 
              sanitized.getCompany(), 
              sanitized.getDescription() != null ? sanitized.getDescription().length() : 0);

          return new AnalysisActivities.ParsedJobDetails(
            sanitized.getUrl(),
            sanitized.getSource(),
            sanitized.getTitle(),
            sanitized.getCompany(),
            sanitized.getLocation(),
            null, // Salary - not available in JobPosting
            null, // Team - not available in JobPosting
            sanitized.getDescription() != null ? sanitized.getDescription() : sanitized.getSnippet(),
            new String[] {}, // Requirements - to be populated by AI
            new String[] {} // Tech Stack - to be populated by AI
          );
        } else if ("parseError".equals(type) || "error".equals(type)) {
          String url = node.path("url").asText(null);
          String msg = node
            .path("error")
            .asText(node.path("message").asText("Unknown parse error"));
          throw new RuntimeException(
            "MCP parseError for url=" + url + ": " + msg
          );
        } else if (
          "banner".equals(type) ||
          "start".equals(type) ||
          "source_start".equals(type)
        ) {
          continue;
        } else {
          continue;
        }
      }
      return null;
    }
  }
}
