package dev.demo.jobboard.orchestrator.workflow.impl;

import dev.demo.jobboard.orchestrator.activity.AnalysisActivities;
import dev.demo.jobboard.orchestrator.activity.CrewActivities;
import dev.demo.jobboard.orchestrator.activity.NotifyActivities;
import dev.demo.jobboard.orchestrator.activity.StreamActivities;
import dev.demo.jobboard.orchestrator.workflow.AnalysisWorkflow;
import dev.demo.jobboard.orchestrator.workflow.model.AnalysisRequest;
import io.temporal.activity.ActivityOptions;
import io.temporal.common.RetryOptions;
import io.temporal.workflow.Workflow;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class AnalysisWorkflowImpl implements AnalysisWorkflow {

  private final CrewActivities crew = Workflow.newActivityStub(
    CrewActivities.class,
    ActivityOptions.newBuilder()
      .setStartToCloseTimeout(Duration.ofMinutes(5))
      .setRetryOptions(RetryOptions.newBuilder().setMaximumAttempts(3).build())
      .build()
  );

  private final AnalysisActivities analysis = Workflow.newActivityStub(
    AnalysisActivities.class,
    ActivityOptions.newBuilder()
      .setStartToCloseTimeout(Duration.ofMinutes(5))
      .setRetryOptions(RetryOptions.newBuilder().setMaximumAttempts(3).build())
      .build()
  );

  private final StreamActivities stream = Workflow.newActivityStub(
    StreamActivities.class,
    ActivityOptions.newBuilder()
      .setStartToCloseTimeout(Duration.ofSeconds(10))
      .build()
  );

  private final NotifyActivities notify = Workflow.newActivityStub(
    NotifyActivities.class,
    ActivityOptions.newBuilder()
      .setStartToCloseTimeout(Duration.ofSeconds(10))
      .build()
  );

  @Override
  public void start(AnalysisRequest request) {
    var logger = Workflow.getLogger(getClass().getSimpleName());
    String requestId = request.getRequestId();
    List<String> jobIds = request.getJobIds();
    String resumeText = request.getResumeText();

    String channel = "req:" + requestId;
    logger.info(
      "Starting analysis for requestId={} ({} jobIds)",
      requestId,
      jobIds.size()
    );

    try {
      // Worker-side start marker (distinct from controller's analysisStart)
      stream.emitObj(
        channel,
        requestId,
        "analysis",
        Map.of(
          "kind",
          "analysisStartWorker",
          "stage",
          "starting",
          "message",
          "Worker started analysis workflow",
          "totalJobs",
          jobIds.size()
        )
      );

      // Progress: starting
      stream.emitObj(
        channel,
        requestId,
        "analysis",
        Map.of(
          "kind",
          "analysisProgress",
          "stage",
          "starting",
          "message",
          "Beginning job analysis",
          "totalJobs",
          jobIds.size()
        )
      );

      // Determine if this is a job URL analysis (for detailed parsing) or resume matching analysis
      boolean isUrlAnalysis = jobIds
        .stream()
        .anyMatch(id -> id.startsWith("http"));

      if (isUrlAnalysis) {
        // Handle job URL analysis - parse detailed job information
        handleJobUrlAnalysis(request, channel);
      } else {
        // Handle traditional resume matching analysis
        handleResumeMatchingAnalysis(request, channel);
      }
    } catch (Exception e) {
      logger.error(
        "Analysis failed for requestId={}: {}",
        requestId,
        e.getMessage(),
        e
      );

      stream.emitObj(
        channel,
        requestId,
        "analysis",
        Map.of(
          "kind",
          "analysisError",
          "stage",
          "error",
          "error",
          e.getMessage()
        )
      );
      throw e;
    }
  }

  private void handleJobUrlAnalysis(AnalysisRequest request, String channel) {
    String resumeText = request.getResumeText();
    List<String> jobUrls = request.getJobIds();

    // Use workflow logger
    var logger = Workflow.getLogger(getClass().getSimpleName());

    logger.info("Starting job URL analysis for {} URLs", jobUrls.size());

    for (String jobUrl : jobUrls) {
      try {
        logger.info("[DEBUG] AnalysisWorkflow - Processing URL: {}", jobUrl);
        logger.info("Analyzing job URL: {}", jobUrl);

        // Send parsing start event
        stream.emitObj(
          channel,
          request.getRequestId(),
          "analysis",
          Map.of(
            "kind",
            "parsingStart",
            "stage",
            "parsing",
            "message",
            "Starting job page parsing",
            "url",
            jobUrl,
            "timestamp",
            java.time.Instant.now().toString()
          )
        );

        // Parse job details from URL using MCP
        logger.info("Calling MCP parse for URL: {}", jobUrl);
        logger.info(
          "[DEBUG] AnalysisWorkflow - About to call MCP with URL: {}",
          jobUrl
        );
        AnalysisActivities.ParsedJobDetails parsedDetails =
          analysis.parseJobDetails(jobUrl);
        logger.info(
          "MCP parse completed. Title: {}, Company: {}, Description length: {}",
          parsedDetails.title,
          parsedDetails.company,
          parsedDetails.description != null
            ? parsedDetails.description.length()
            : 0
        );

        // Send parsing complete event with job details
        Map<String, Object> jobDetailsMap = new HashMap<>();
        jobDetailsMap.put("url", parsedDetails.url);
        jobDetailsMap.put("title", parsedDetails.title);
        jobDetailsMap.put("company", parsedDetails.company);
        jobDetailsMap.put("location", parsedDetails.location);
        jobDetailsMap.put("description", parsedDetails.description);
        jobDetailsMap.put("salary", parsedDetails.salary);
        jobDetailsMap.put("requirements", parsedDetails.requirements);
        jobDetailsMap.put("techStack", parsedDetails.techStack);
        logger.info("Job details prepared for parsingComplete event");

        stream.emitObj(
          channel,
          request.getRequestId(),
          "analysis",
          Map.of(
            "kind",
            "parsingComplete",
            "stage",
            "aiAnalysis",
            "jobDetails",
            jobDetailsMap,
            "timestamp",
            java.time.Instant.now().toString()
          )
        );

        // Perform AI analysis on the job details
        stream.emitObj(
          channel,
          request.getRequestId(),
          "analysis",
          Map.of(
            "kind",
            "aiAnalysisStart",
            "stage",
            "aiAnalysis",
            "message",
            "Analyzing job with AI",
            "timestamp",
            java.time.Instant.now().toString()
          )
        );

        logger.info(
          "Calling AI analysis for job: {} at company: {}",
          parsedDetails.title,
          parsedDetails.company
        );
        logger.debug(
          "Job description length: {}",
          parsedDetails.description != null
            ? parsedDetails.description.length()
            : 0
        );

        logger.info(
          "About to call AI analysis with description length: {}",
          parsedDetails.description != null
            ? parsedDetails.description.length()
            : 0
        );
        AnalysisActivities.AnalysisResult aiResult = analysis.analyzeJobWithAI(
          parsedDetails.description,
          parsedDetails.title,
          parsedDetails.company
        );

        logger.info("AI analysis completed successfully");

        // Send AI analysis complete event
        Map<String, Object> aiResultsMap = new HashMap<>();
        aiResultsMap.put("companyInfo", aiResult.companyInfo);
        aiResultsMap.put("salaryRange", aiResult.salaryRange);
        aiResultsMap.put("roleDescription", aiResult.roleDescription);
        aiResultsMap.put("roleDuties", aiResult.roleDuties);
        aiResultsMap.put("requirements", aiResult.requirements);
        aiResultsMap.put("techStack", aiResult.techStack);
        aiResultsMap.put("leadershipRole", aiResult.leadershipRole);
        aiResultsMap.put("softSkills", aiResult.softSkills);
        aiResultsMap.put("experienceLevel", aiResult.experienceLevel);

        logger.info("Sending AI analysis complete event with results");

        stream.emitObj(
          channel,
          request.getRequestId(),
          "analysis",
          Map.of(
            "kind",
            "aiAnalysisComplete",
            "stage",
            "complete",
            "aiResults",
            aiResultsMap,
            "timestamp",
            java.time.Instant.now().toString()
          )
        );
      } catch (Exception e) {
        logger.error(
          "Error analyzing job URL {}: {}",
          jobUrl,
          e.getMessage(),
          e
        );

        stream.emitObj(
          channel,
          request.getRequestId(),
          "analysis",
          Map.of(
            "kind",
            "analysisError",
            "stage",
            "error",
            "error",
            "Error analyzing job URL " + jobUrl + ": " + e.getMessage(),
            "url",
            jobUrl
          )
        );
      }
    }

    // Send final completion event
    stream.emitObj(
      channel,
      request.getRequestId(),
      "analysis",
      Map.of(
        "kind",
        "analysisComplete",
        "stage",
        "complete",
        "message",
        "Job URL analysis completed",
        "timestamp",
        java.time.Instant.now().toString()
      )
    );

    // Notify API to close the SSE stream for this analysis request
    notify.sourceComplete(request.getRequestId(), "analysis");
    logger.info(
      "Job URL analysis completed for requestId={}",
      request.getRequestId()
    );
  }

  private void handleResumeMatchingAnalysis(
    AnalysisRequest request,
    String channel
  ) {
    String resumeText = request.getResumeText();
    List<String> jobIds = request.getJobIds();

    // Use workflow logger
    var logger = Workflow.getLogger(getClass().getSimpleName());

    // Analyze each job against resume
    double totalScore = 0.0;
    int analyzedCount = 0;
    StringBuilder insights = new StringBuilder();

    for (String jobId : jobIds) {
      logger.info("Analyzing job: {}", jobId);

      // Mock job data - in real implementation, you'd fetch from database
      String jobTitle = "Software Engineer";
      String company = "Tech Company";

      // Analyze the job fit
      CrewActivities.AnalysisResult result = crew.analyze(
        resumeText,
        jobId,
        jobTitle,
        company
      );

      totalScore += result.getScore();
      analyzedCount++;
      insights
        .append("Job ")
        .append(jobId)
        .append(": ")
        .append(result.getRationale())
        .append("\n");

      // Send progress update
      stream.emitObj(
        channel,
        request.getRequestId(),
        "analysis",
        Map.of(
          "kind",
          "jobAnalyzed",
          "jobId",
          jobId,
          "score",
          result.getScore(),
          "rationale",
          result.getRationale(),
          "progress",
          analyzedCount,
          "total",
          jobIds.size()
        )
      );
    }

    // Generate final recommendations
    double avgScore = analyzedCount == 0 ? 0.0 : totalScore / analyzedCount;

    stream.emitObj(
      channel,
      request.getRequestId(),
      "analysis",
      Map.of(
        "kind",
        "generatingResume",
        "stage",
        "resume_generation",
        "message",
        "Generating tailored resume and cover letter"
      )
    );

    String generatedResume = generateResume(
      resumeText,
      insights.toString(),
      avgScore
    );
    String generatedCoverLetter = generateCoverLetter(
      resumeText,
      insights.toString()
    );

    // Final results
    stream.emitObj(
      channel,
      request.getRequestId(),
      "analysis",
      Map.of(
        "kind",
        "analysisComplete",
        "stage",
        "complete",
        "results",
        Map.of(
          "resume",
          generatedResume,
          "coverLetter",
          generatedCoverLetter,
          "atsScore",
          (int) (avgScore * 100),
          "insights",
          List.of(
            "Average match score: " +
              String.format("%.1f", avgScore * 100) +
              "%",
            "Analyzed " + analyzedCount + " job opportunities",
            "Best matches found in " + jobIds.size() + " positions"
          )
        )
      )
    );

    // Notify API to close the SSE stream for this analysis request
    notify.sourceComplete(request.getRequestId(), "analysis");
    logger.info(
      "Resume matching analysis completed for requestId={}",
      request.getRequestId()
    );
  }

  private String generateResume(
    String originalResume,
    String insights,
    double avgScore
  ) {
    return (
      "TAILORED RESUME\n\n" +
      "Based on your profile and job analysis:\n" +
      originalResume +
      "\n\n" +
      "KEY HIGHLIGHTS FOR TARGET ROLES:\n" +
      "• Match Score: " +
      String.format("%.0f", avgScore * 100) +
      "%\n" +
      "• Optimized for ATS systems\n" +
      "• Tailored keywords included\n\n" +
      "INSIGHTS:\n" +
      insights
    );
  }

  private String generateCoverLetter(String resumeText, String insights) {
    return (
      "TAILORED COVER LETTER\n\n" +
      "Dear Hiring Manager,\n\n" +
      "I am excited to apply for the position. Based on my experience and the role requirements:\n\n" +
      resumeText +
      "\n\n" +
      "My background aligns well with your needs, as evidenced by our analysis.\n\n" +
      "Best regards,\n" +
      "[Your Name]"
    );
  }
}
