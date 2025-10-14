package dev.demo.jobboard.orchestrator.controller;

import dev.demo.jobboard.orchestrator.workflow.CrawlWorkflow;
import io.temporal.client.WorkflowClient;
import io.temporal.client.WorkflowOptions;

import java.io.IOException;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import com.fasterxml.jackson.databind.ObjectMapper;

import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import dev.demo.jobboard.orchestrator.sse.SseEventBus;
import org.springframework.http.MediaType;
import jakarta.servlet.http.HttpServletResponse;

@RestController
@RequestMapping("/api")
public class CrawlController {

  private final WorkflowClient client;
  private final SseEventBus eventBus;
  private final ScheduledExecutorService heartbeats = Executors.newSingleThreadScheduledExecutor();

  private final ObjectMapper objectMapper;

  private static final Logger logger = LoggerFactory.getLogger(
    CrawlController.class
  );

  public CrawlController(WorkflowClient client, ObjectMapper objectMapper, SseEventBus eventBus) {
    this.objectMapper = objectMapper;
    this.client = client;
    this.eventBus = eventBus;
  }

  @PostMapping("/crawl")
  public Map<String, Object> startCrawl(
    @RequestParam(name = "sources") String sources,
    @RequestParam(name = "keywords") String keywords,
    @RequestParam(name = "location", defaultValue = "") String location,
    @RequestParam(name = "remoteOnly", defaultValue = "false") boolean remoteOnly,
    @RequestParam(name = "maxPages", defaultValue = "1") int maxPages,
    @RequestParam(
      name = "perSourceLimit",
      defaultValue = "50"
    ) int perSourceLimit
  ) {
    if (sources == null || sources.isBlank() || keywords == null || keywords.isBlank()) {
      throw new IllegalArgumentException("sources and keywords are required");
    }

    final String workflowId = "crawl-" + UUID.randomUUID();
    try {
      List<String> sourcesList = Arrays.asList(sources.split(","));
      CrawlWorkflow.CrawlRequest crawlRequest = new CrawlWorkflow.CrawlRequest(
        sourcesList,
        keywords,
        perSourceLimit,
        Math.max(1, maxPages)
      );

      CrawlWorkflow workflow = client.newWorkflowStub(
        CrawlWorkflow.class,
        WorkflowOptions.newBuilder()
          .setTaskQueue(WorkflowController.JOB_BOARD_TASK_QUEUE)
          .setWorkflowId(workflowId)
          .build()
      );

      WorkflowClient.start(workflow::start, crawlRequest);

      logger.info("CrawlController.startCrawl: started workflowId={}", workflowId);

      return Map.of(
        "status", "started",
        "requestId", workflowId,
        "runId", workflowId,
        "sseUrl", "/api/stream/crawl/" + workflowId
      );
    } catch (Exception ex) {
      // Surface as upstream issue so UI gets a clear message instead of 500
      throw new dev.demo.jobboard.orchestrator.util.UpstreamException(
        "UPSTREAM_UNAVAILABLE",
        "Failed to start crawl workflow",
        "Temporal",
        null,
        null,
        ex
      );
    }
  }

  @GetMapping(path = "/stream/crawl/{runId}", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
  public SseEmitter stream(@PathVariable("runId") String runId, HttpServletResponse response) {
      // Critical SSE headers
      response.setHeader("Cache-Control", "no-cache, no-transform");
      response.setHeader("Connection", "keep-alive");
      response.setHeader("X-Accel-Buffering", "no"); // Disable proxy buffering for SSE

      final String channel = "req:" + runId;
      SseEmitter emitter = eventBus.subscribe(channel, response);

      // Initial handshake + heartbeat
      try {
          // Publish initial events via the bus so they reach all subscribers
          eventBus.publish(channel, "crawlStart", Map.of(
              "source", "multiple",
              "query", keywordsFromRun(runId),
              "maxPages", 1,
              "perSourceLimit", 50
          ));

          // Synthetic job event to validate delivery
          Map<String, Object> demoJob = Map.of(
              "id", "demo-" + runId,
              "title", "Demo Software Engineer",
              "company", "DemoCorp",
              "location", "Remote",
              "url", "https://example.com/jobs/demo",
              "source", "demo",
              "description", "This is a demo job emitted to verify SSE pipeline."
          );
          eventBus.publish(channel, "job", Map.of("job", demoJob));
      } catch (Exception e) {
          // Emit SSE-compliant error and complete instead of propagating
          try {
              eventBus.publish(channel, "error", Map.of(
                  "code", "STREAM_INIT_FAILED",
                  "message", "Failed to initialize SSE stream"
              ));
          } catch (Exception ignore) {}
          emitter.complete();
          return emitter;
      }

      ScheduledFuture<?> hb = heartbeats.scheduleAtFixedRate(() -> {
          try {
              emitter.send(SseEmitter.event().comment("ping " + System.currentTimeMillis()));
          } catch (Exception ex) {
              // client likely closed; let lifecycle handlers remove
          }
      }, 15, 15, TimeUnit.SECONDS);

      // Setup lifecycle handlers
      emitter.onCompletion(() -> {
          eventBus.unsubscribe(channel, emitter);
      });
      emitter.onTimeout(() -> {
          eventBus.unsubscribe(channel, emitter);
      });
      emitter.onError((ex) -> {
          try {
              Map<String, Object> err = Map.of(
                  "type", "error",
                  "timestamp", java.time.Instant.now().toString(),
                  "correlationId", runId,
                  "data", Map.of(
                      "code", "STREAM_ERROR",
                      "message", "SSE stream encountered an error"
                  )
              );
              emitter.send(SseEmitter.event().name("error").data(err));
          } catch (Exception ignore) {}
          eventBus.unsubscribe(channel, emitter);
      });

      return emitter;
  }

  // Debug endpoint: emits a demo job immediately to validate SSE/UI wiring
  @GetMapping(path = "/stream/debug/{id}", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
  public SseEmitter debugStream(@PathVariable("id") String id, HttpServletResponse response) {
      response.setHeader("Cache-Control", "no-cache, no-transform");
      response.setHeader("Connection", "keep-alive");
      response.setHeader("X-Accel-Buffering", "no");

      SseEmitter emitter = new SseEmitter(0L);
      try {
          Map<String, Object> start = Map.of(
              "type", "crawlStart",
              "timestamp", java.time.Instant.now().toString(),
              "correlationId", id,
              "data", Map.of(
                  "source", "debug",
                  "query", "demo",
                  "maxPages", 1,
                  "perSourceLimit", 1
              )
          );
          emitter.send(SseEmitter.event().name("crawlStart").data(start));

          Map<String, Object> demoJob = Map.of(
              "id", "debug-" + id,
              "title", "Debug Software Engineer",
              "company", "DebugCorp",
              "location", "Remote",
              "url", "https://example.com/jobs/debug",
              "source", "debug",
              "description", "This is a debug job to validate SSE delivery."
          );

          Map<String, Object> job = Map.of(
              "type", "job",
              "timestamp", java.time.Instant.now().toString(),
              "correlationId", id,
              "data", Map.of("job", demoJob)
          );
          emitter.send(SseEmitter.event().name("job").data(job));
      } catch (Exception e) {
          try {
              Map<String, Object> err = Map.of(
                  "type", "error",
                  "timestamp", java.time.Instant.now().toString(),
                  "correlationId", id,
                  "data", Map.of(
                      "code", "DEBUG_STREAM_ERROR",
                      "message", "Failed to emit debug events"
                  )
              );
              emitter.send(SseEmitter.event().name("error").data(err));
          } catch (Exception ignore) {}
      }
      return emitter;
  }

  private String keywordsFromRun(String runId) {
      // Best-effort; if unavailable, return empty. In real flow, carry context via channel.
      return "";
  }

}
