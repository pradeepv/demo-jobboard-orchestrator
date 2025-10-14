package dev.demo.jobboard.orchestrator.activity.impl;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;

import com.fasterxml.jackson.databind.ObjectMapper;

import dev.demo.jobboard.orchestrator.activity.AnalysisActivities;
import dev.demo.jobboard.orchestrator.mcp.McpClient;
import dev.demo.jobboard.orchestrator.service.PromptTemplateService;
import dev.demo.jobboard.orchestrator.util.JsonSanitizer;

public class AnalysisActivitiesImpl implements AnalysisActivities {

  private static final Logger log = LoggerFactory.getLogger(
    AnalysisActivitiesImpl.class
  );

  private final McpClient mcpClient;
  private final ChatClient chatClient;
  private final PromptTemplateService promptTemplateService;
  private final ObjectMapper jsonMapper;

  public AnalysisActivitiesImpl(
    McpClient mcpClient,
    ChatClient chatClient,
    PromptTemplateService promptTemplateService
  ) {
    this.mcpClient = mcpClient;
    this.chatClient = chatClient;
    this.promptTemplateService = promptTemplateService;
    this.jsonMapper = new ObjectMapper();
  }

  @Override
  public ParsedJobDetails parseJobDetails(String url) {
    log.info("Parsing job details for URL: {}", url);
    log.debug(
      "[DEBUG] AnalysisActivitiesImpl - About to call MCP with URL: {}",
      url
    );
    return mcpClient.parseJobUrl(url);
  }

  @Override
  public AnalysisResult analyzeJobWithAI(
    String jobDescription,
    String jobTitle,
    String company
  ) {
    log.info(
      "Analyzing job with AI for title: {} at company: {}",
      jobTitle,
      company
    );
    log.debug(
      "Job description: {}",
      jobDescription != null ? jobDescription : "No description provided"
    );

    try {
      String systemPrompt = promptTemplateService.getSystemPrompt();
      String userPrompt = promptTemplateService.formatUserPrompt(
        jobTitle != null ? jobTitle : "Unknown",
        company != null ? company : "Unknown",
        jobDescription != null ? jobDescription : "No description provided"
      );
      log.info("AI request system prompt:\n{}", systemPrompt);
      log.info("AI request user prompt:\n{}", userPrompt);

      log.debug("Calling AI service...");
      String jsonResponse = chatClient
        .prompt()
        .system(systemPrompt)
        .user(userPrompt)
        .call()
        .content();
      log.debug(
        "AI service returned response, length: {}",
        jsonResponse != null ? jsonResponse.length() : 0
      );
      log.info("Raw AI response from chat:\n{}", jsonResponse);

      // Clean up the response to ensure it's valid JSON
      if (jsonResponse != null) {
        jsonResponse = jsonResponse.trim();
        if (jsonResponse.startsWith("```json")) {
          jsonResponse = jsonResponse
            .substring(7, jsonResponse.length() - 3)
            .trim();
        }
      }

      if (jsonResponse == null || jsonResponse.isEmpty()) {
        log.warn("Received empty response from AI service, using fallback analysis");
        return createFallbackAnalysisResult(jobTitle, company, jobDescription);
      }

      // Apply robust JSON sanitization
      String sanitizedResponse = JsonSanitizer.sanitizeJson(jsonResponse);
      log.debug("Sanitized AI Response: {}", sanitizedResponse);

      AnalysisResult result = null;
      try {
        result = jsonMapper.readValue(sanitizedResponse, AnalysisResult.class);
        log.debug("Successfully parsed AI response into AnalysisResult");
        
        // Normalize any null or empty fields to "Not Available"
        result = normalizeAnalysisResult(result);
        
        return result;
      } catch (Exception jsonError) {
        log.error("JSON parsing failed even after sanitization. Original: {}, Sanitized: {}", jsonResponse, sanitizedResponse, jsonError);

        // Check if it's specifically a JSON token error or any other parsing error
        if (jsonError.getMessage() != null &&
            (jsonError.getMessage().contains("Unrecognized token") ||
             jsonError.getMessage().contains("JsonParseException"))) {
          log.warn("AI response contains invalid JSON format, using fallback analysis");
          return createFallbackAnalysisResult(jobTitle, company, jobDescription);
        }

        // For any other parsing errors, also use fallback
        log.warn("JSON parsing failed for unknown reason, using fallback analysis");
        return createFallbackAnalysisResult(jobTitle, company, jobDescription);
      }
    } catch (Exception e) {
      log.error(
        "Error analyzing job with AI for title: {} at company: {}",
        jobTitle,
        company,
        e
      );

      // Check if it's a model/API error and provide fallback analysis
      if (e.getMessage() != null && (
          e.getMessage().contains("Model Not Exist") ||
          e.getMessage().contains("invalid_request_error") ||
          e.getMessage().contains("400") ||
          e.getMessage().contains("API")
      )) {
        log.warn("AI model error detected, providing fallback analysis");
        return createFallbackAnalysisResult(jobTitle, company, jobDescription);
      }

      // In case of any other error, return an error-representing result
      return new AnalysisResult(
        "Error analyzing job: " + e.getMessage(),
        null,
        "Error occurred during AI analysis",
        new String[] {},
        new String[] {},
        new String[] {},
        false,
        new String[] {},
        null
      );
    }
  }

  /**
   * Create a fallback analysis result when AI fails
   */
  private AnalysisResult createFallbackAnalysisResult(String jobTitle, String company, String jobDescription) {
    log.info("Creating fallback analysis for job: {} at {}", jobTitle, company);

    // Extract information from job description for fallback analysis
    String description = jobDescription != null ? jobDescription.toLowerCase() : "";

    // Determine experience level
    String experienceLevel = "Mid-level";
    if (description.contains("senior") || description.contains("lead") || description.contains("principal")) {
      experienceLevel = "Senior";
    } else if (description.contains("junior") || description.contains("entry") || description.contains("new grad")) {
      experienceLevel = "Junior";
    }

    // Extract tech stack
    java.util.List<String> techStack = new java.util.ArrayList<>();
    if (description.contains("java")) techStack.add("Java");
    if (description.contains("python")) techStack.add("Python");
    if (description.contains("javascript") || description.contains("typescript")) techStack.add("JavaScript/TypeScript");
    if (description.contains("react")) techStack.add("React");
    if (description.contains("spring")) techStack.add("Spring Boot");
    if (description.contains("aws") || description.contains("cloud")) techStack.add("AWS/Cloud");
    if (description.contains("docker") || description.contains("kubernetes")) techStack.add("Docker/Kubernetes");
    if (description.contains("sql")) techStack.add("SQL");
    if (techStack.isEmpty()) {
      techStack.add("Software Development");
      techStack.add("Cloud Technologies");
    }

    // Extract role duties
    java.util.List<String> duties = new java.util.ArrayList<>();
    if (description.contains("develop") || description.contains("build")) duties.add("Software development and implementation");
    if (description.contains("design") || description.contains("architecture")) duties.add("System design and architecture");
    if (description.contains("test") || description.contains("quality")) duties.add("Testing and quality assurance");
    if (description.contains("collaborat") || description.contains("team")) duties.add("Team collaboration and code review");
    if (duties.isEmpty()) {
      duties.add("Technical development");
      duties.add("Problem solving");
      duties.add("Team collaboration");
    }

    // Extract requirements
    java.util.List<String> requirements = new java.util.ArrayList<>();
    if (description.contains("experience") || description.contains("years")) requirements.add("Relevant professional experience");
    if (description.contains("degree") || description.contains("bachelor")) requirements.add("Computer Science degree or equivalent");
    if (description.contains("communicat")) requirements.add("Strong communication skills");
    if (description.contains("problem") || description.contains("analytical")) requirements.add("Problem-solving ability");
    if (requirements.isEmpty()) {
      requirements.add("Strong programming skills");
      requirements.add("Team collaboration experience");
      requirements.add("Problem-solving ability");
    }

    // Determine leadership role
    boolean leadershipRole = description.contains("lead") || description.contains("manager") || description.contains("direct");

    // Estimate salary range based on experience and tech
    int baseSalary = "Senior".equals(experienceLevel) ? 140000 : "Junior".equals(experienceLevel) ? 80000 : 110000;
    String salaryRange = "$" + baseSalary + " - $" + (baseSalary + 40000);

    // Generate company info
    String companyInfo = company + " is a technology company offering opportunities for " + experienceLevel.toLowerCase() + " professionals.";

    // Generate role description
    String roleDescription = jobTitle + " position involving " + String.join(", ", duties.subList(0, Math.min(2, duties.size()))).toLowerCase() + " in a collaborative environment.";

    return new AnalysisResult(
      companyInfo,
      salaryRange,
      roleDescription,
      duties.toArray(new String[0]),
      requirements.toArray(new String[0]),
      techStack.toArray(new String[0]),
      leadershipRole,
      new String[]{"Communication", "Problem-solving", "Collaboration", "Adaptability"},
      experienceLevel
    );
  }

  /**
   * Normalize analysis result to replace null or empty values with "Not Available"
   */
  private AnalysisResult normalizeAnalysisResult(AnalysisResult result) {
    if (result == null) {
      return result;
    }

    String companyInfo = isNullOrEmpty(result.companyInfo) ? "Not Available" : result.companyInfo;
    String salaryRange = isNullOrEmpty(result.salaryRange) ? "Not Available" : result.salaryRange;
    String roleDescription = isNullOrEmpty(result.roleDescription) ? "Not Available" : result.roleDescription;
    String experienceLevel = isNullOrEmpty(result.experienceLevel) ? "Not Available" : result.experienceLevel;

    // For arrays, keep them as-is (empty arrays are fine)
    String[] roleDuties = result.roleDuties != null ? result.roleDuties : new String[0];
    String[] requirements = result.requirements != null ? result.requirements : new String[0];
    String[] techStack = result.techStack != null ? result.techStack : new String[0];
    String[] softSkills = result.softSkills != null ? result.softSkills : new String[0];

    // Leadership role is a primitive boolean, so just use the value as-is
    boolean leadershipRole = result.leadershipRole;

    log.debug("Normalized result - companyInfo: {}, salaryRange: {}, roleDescription: {}, experienceLevel: {}", 
        companyInfo, salaryRange, roleDescription, experienceLevel);

    return new AnalysisResult(
      companyInfo,
      salaryRange,
      roleDescription,
      roleDuties,
      requirements,
      techStack,
      leadershipRole,
      softSkills,
      experienceLevel
    );
  }

  /**
   * Check if a string is null or empty/blank
   */
  private boolean isNullOrEmpty(String value) {
    return value == null || value.trim().isEmpty() || "null".equalsIgnoreCase(value.trim());
  }
}
