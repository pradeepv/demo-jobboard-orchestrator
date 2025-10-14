package dev.demo.jobboard.orchestrator.config;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.ai.openai.api.OpenAiApi;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;

@Configuration
public class AiProviderConfig {

  @Value("${spring.ai.openai.api-key:}")
  private String openaiApiKey;

  @Value("${spring.ai.openai.base-url:https://api.openai.com/v1}")
  private String openaiBaseUrl;

  @Value("${spring.ai.deepseek.api-key:}")
  private String deepseekApiKey;

  @Value("${spring.ai.deepseek.base-url:https://api.deepseek.com}")
  private String deepseekBaseUrl;

  @Value("${jobboard.ai.provider:mock}")
  private String aiProvider;

  @Bean
  @Primary
  @ConditionalOnMissingBean(ChatModel.class)
  public ChatModel primaryChatModel() {
    // Check if we should use mock provider (default for development/testing)
    if ("mock".equalsIgnoreCase(aiProvider)) {
      System.out.println(
        "Using mock AI provider for development/testing. Set jobboard.ai.provider=openai|deepseek and valid API key to enable real AI."
      );
      return new MockChatModel();
    }

    // Check if we should use DeepSeek
    if ("deepseek".equalsIgnoreCase(aiProvider)) {
      if (isValidApiKey(deepseekApiKey)) {
        try {
          // DeepSeek is OpenAI-compatible, so we can use the OpenAI client
          OpenAiApi deepseekApi = new OpenAiApi(
            deepseekBaseUrl,
            deepseekApiKey
          );
          System.out.println(
            "Using DeepSeek provider with API key: " +
              maskApiKey(deepseekApiKey) + " at base URL: " + deepseekBaseUrl
          );

          // Create OpenAI chat model for DeepSeek
          // Note: DeepSeek API may use a different default model name
          OpenAiChatModel deepseekModel = new OpenAiChatModel(deepseekApi);

          System.out.println("DeepSeek chat model initialized successfully with model: deepseek-chat");
          return deepseekModel;
        } catch (Exception e) {
          System.err.println(
            "Failed to initialize DeepSeek, falling back to mock: " +
              e.getMessage()
          );
          e.printStackTrace();
        }
      } else {
        System.err.println(
          "No valid DeepSeek API key found. Please set spring.ai.deepseek.api-key with your DeepSeek API key."
        );
      }
    }

    // Check if we have a valid OpenAI configuration
    if (isValidApiKey(openaiApiKey)) {
      try {
        OpenAiApi openAiApi = new OpenAiApi(openaiBaseUrl, openaiApiKey);
        System.out.println(
          "Using real OpenAI provider with API key: " + maskApiKey(openaiApiKey)
        );
        return new OpenAiChatModel(openAiApi);
      } catch (Exception e) {
        System.err.println(
          "Failed to initialize OpenAI, falling back to mock: " + e.getMessage()
        );
      }
    }

    // Default to mock model for development/testing without valid API keys
    System.out.println(
      "No valid AI API key found, using mock model. To enable real AI, set a valid API key and jobboard.ai.provider=openai|deepseek."
    );
    return new MockChatModel();
  }

  @Bean
  public ChatClient chatClient(ChatModel chatModel) {
    return ChatClient.builder(chatModel).build();
  }

  private boolean isValidApiKey(String key) {
    return (
      key != null &&
      !key.isEmpty() &&
      !key.contains("dummy") &&
      (key.startsWith("sk-") || key.startsWith("Bearer ") || key.length() > 20)
    );
  }

  private String maskApiKey(String key) {
    if (key == null || key.length() < 8) return "***INVALID***";
    return key.substring(0, 8) + "..." + key.substring(key.length() - 4);
  }

  // Mock chat model for testing without API keys
  public static class MockChatModel implements ChatModel {

    @Override
    public ChatResponse call(Prompt prompt) {
      // Extract job information from the prompt to analyze actual content
      String promptContent = prompt.getInstructions().toString();

      // Analyze the actual job description content from the prompt
      String mockJsonResponse = analyzeJobDescription(promptContent);

      return new ChatResponse(
        java.util.List.of(
          new org.springframework.ai.chat.model.Generation(
            new org.springframework.ai.chat.messages.AssistantMessage(
              mockJsonResponse
            )
          )
        )
      );
    }

    private String analyzeJobDescription(String promptContent) {
      // Extract key information from the job description
      String company = extractCompany(promptContent);
      String roleTitle = extractRoleTitle(promptContent);
      String experienceLevel = determineExperienceLevel(promptContent);
      String[] techStack = extractTechStack(promptContent);
      String[] duties = extractRoleDuties(promptContent);
      String[] requirements = extractRequirements(promptContent);
      boolean leadershipRole = determineLeadershipRole(promptContent);
      String salaryRange = estimateSalaryRange(experienceLevel, techStack);

      // Generate analysis based on actual content
      String jsonResponse = """
      {
        "companyInfo": %s,
        "salaryRange": %s,
        "roleDescription": %s,
        "roleDuties": %s,
        "requirements": %s,
        "techStack": %s,
        "leadershipRole": %s,
        "softSkills": ["Communication", "Problem-solving", "Collaboration", "Adaptability"],
        "experienceLevel": %s
      }
      """.formatted(
          quoteString(generateCompanyInfo(company, promptContent)),
          quoteString(salaryRange),
          quoteString(generateRoleDescription(roleTitle, promptContent)),
          toJsonArray(duties),
          toJsonArray(requirements),
          toJsonArray(techStack),
          leadershipRole,
          quoteString(experienceLevel)
        );

      // Validate and fix JSON before returning
      return validateAndFixJson(jsonResponse);
    }

    private String extractCompany(String content) {
      // Try to extract company name from common patterns
      if (content.contains("Company:")) {
        int start = content.indexOf("Company:") + 8;
        int end = content.indexOf("\n", start);
        if (end > start) {
          return content.substring(start, end).trim();
        }
      }
      return "Technology Company";
    }

    private String extractRoleTitle(String content) {
      // Try to extract role title from common patterns
      if (content.contains("Title:")) {
        int start = content.indexOf("Title:") + 6;
        int end = content.indexOf("\n", start);
        if (end > start) {
          return content.substring(start, end).trim();
        }
      }
      return "Software Engineer";
    }

    private String determineExperienceLevel(String content) {
      // Analyze content to determine experience level
      String lowerContent = content.toLowerCase();
      if (
        lowerContent.contains("senior") ||
        lowerContent.contains("lead") ||
        lowerContent.contains("principal")
      ) {
        return "Senior";
      } else if (
        lowerContent.contains("junior") ||
        lowerContent.contains("entry") ||
        lowerContent.contains("new grad")
      ) {
        return "Junior";
      } else if (
        lowerContent.contains("mid") || lowerContent.contains("intermediate")
      ) {
        return "Mid-level";
      }
      return "Mid-level";
    }

    private String[] extractTechStack(String content) {
      // Extract technology stack from job description
      java.util.List<String> tech = new java.util.ArrayList<>();
      String lowerContent = content.toLowerCase();

      if (
        lowerContent.contains("java") || lowerContent.contains("spring")
      ) tech.add("Java");
      if (lowerContent.contains("python")) tech.add("Python");
      if (
        lowerContent.contains("javascript") ||
        lowerContent.contains("typescript") ||
        lowerContent.contains("react")
      ) tech.add("JavaScript/TypeScript");
      if (
        lowerContent.contains("sql") || lowerContent.contains("database")
      ) tech.add("SQL");
      if (
        lowerContent.contains("aws") || lowerContent.contains("cloud")
      ) tech.add("AWS/Cloud");
      if (
        lowerContent.contains("docker") || lowerContent.contains("kubernetes")
      ) tech.add("Docker/Kubernetes");
      if (
        lowerContent.contains("c++") || lowerContent.contains("cpp")
      ) tech.add("C++");
      if (
        lowerContent.contains("go") || lowerContent.contains("golang")
      ) tech.add("Go");
      if (lowerContent.contains("rust")) tech.add("Rust");

      if (tech.isEmpty()) {
        return new String[] { "Java", "Python", "SQL", "Cloud Platforms" };
      }
      return tech.toArray(new String[0]);
    }

    private String[] extractRoleDuties(String content) {
      // Extract role duties from job description
      java.util.List<String> duties = new java.util.ArrayList<>();
      String lowerContent = content.toLowerCase();

      if (
        lowerContent.contains("develop") ||
        lowerContent.contains("build") ||
        lowerContent.contains("code")
      ) duties.add("Software development and implementation");
      if (
        lowerContent.contains("design") || lowerContent.contains("architecture")
      ) duties.add("System design and architecture");
      if (
        lowerContent.contains("test") || lowerContent.contains("quality")
      ) duties.add("Testing and quality assurance");
      if (
        lowerContent.contains("deploy") || lowerContent.contains("release")
      ) duties.add("Deployment and release management");
      if (
        lowerContent.contains("collaborat") || lowerContent.contains("team")
      ) duties.add("Team collaboration and code review");
      if (
        lowerContent.contains("optimiz") || lowerContent.contains("performance")
      ) duties.add("Performance optimization");
      if (
        lowerContent.contains("mentor") || lowerContent.contains("guide")
      ) duties.add("Mentoring and knowledge sharing");

      if (duties.isEmpty()) {
        return new String[] {
          "Technical development",
          "System design",
          "Code review",
          "Collaboration with team members",
        };
      }
      return duties.toArray(new String[0]);
    }

    private String[] extractRequirements(String content) {
      // Extract requirements from job description
      java.util.List<String> reqs = new java.util.ArrayList<>();
      String lowerContent = content.toLowerCase();

      if (
        lowerContent.contains("experience") || lowerContent.contains("years")
      ) reqs.add("Relevant professional experience");
      if (
        lowerContent.contains("degree") ||
        lowerContent.contains("bachelor") ||
        lowerContent.contains("master")
      ) reqs.add("Computer Science degree or equivalent");
      if (
        lowerContent.contains("communicat") || lowerContent.contains("team")
      ) reqs.add("Strong communication and collaboration skills");
      if (
        lowerContent.contains("problem") || lowerContent.contains("analytical")
      ) reqs.add("Problem-solving and analytical thinking");

      if (reqs.isEmpty()) {
        return new String[] {
          "Strong programming skills",
          "Problem-solving ability",
          "Team collaboration experience",
        };
      }
      return reqs.toArray(new String[0]);
    }

    private boolean determineLeadershipRole(String content) {
      String lowerContent = content.toLowerCase();
      return (
        lowerContent.contains("lead") ||
        lowerContent.contains("manager") ||
        lowerContent.contains("direct") ||
        lowerContent.contains("head")
      );
    }

    private String estimateSalaryRange(
      String experienceLevel,
      String[] techStack
    ) {
      // Simple salary estimation based on experience and tech stack
      int baseSalary;
      switch (experienceLevel) {
        case "Junior":
          baseSalary = 80000;
          break;
        case "Senior":
          baseSalary = 140000;
          break;
        default:
          baseSalary = 110000;
      }

      // Adjust for high-demand technologies
      for (String tech : techStack) {
        if (
          tech.contains("C++") ||
          tech.contains("Rust") ||
          tech.contains("Distributed")
        ) {
          baseSalary += 10000;
        }
      }

      return "$" + baseSalary + " - $" + (baseSalary + 40000);
    }

    private String generateCompanyInfo(String company, String content) {
      // Generate company info based on content analysis
      String lowerContent = content.toLowerCase();
      if (lowerContent.contains("database") || lowerContent.contains("db")) {
        return (
          company +
          " specializes in database technology and data management solutions."
        );
      } else if (
        lowerContent.contains("ai") || lowerContent.contains("machine learning")
      ) {
        return (
          company +
          " focuses on artificial intelligence and machine learning technologies."
        );
      } else if (
        lowerContent.contains("saas") ||
        lowerContent.contains("software as a service")
      ) {
        return company + " provides Software as a Service (SaaS) solutions.";
      } else if (
        lowerContent.contains("startup") || lowerContent.contains("yc")
      ) {
        return company + " is a technology startup company.";
      }
      return company + " is a technology company in the software industry.";
    }

    private String generateRoleDescription(String roleTitle, String content) {
      // Generate role description based on content analysis
      String lowerContent = content.toLowerCase();
      if (lowerContent.contains("database") || lowerContent.contains("db")) {
        return (
          roleTitle +
          " responsible for database development, optimization, and performance tuning."
        );
      } else if (
        lowerContent.contains("frontend") ||
        lowerContent.contains("ui") ||
        lowerContent.contains("ux")
      ) {
        return (
          roleTitle +
          " responsible for user interface development and user experience optimization."
        );
      } else if (
        lowerContent.contains("backend") || lowerContent.contains("api")
      ) {
        return (
          roleTitle + " responsible for server-side development and API design."
        );
      } else if (
        lowerContent.contains("full stack") ||
        lowerContent.contains("full-stack")
      ) {
        return (
          roleTitle + " responsible for both frontend and backend development."
        );
      }
      return (
        roleTitle +
        " responsible for software development and technical implementation."
      );
    }

    // Helper method to properly quote strings for JSON
    private String quoteString(String str) {
      if (str == null) return "null";
      // Escape quotes and backslashes for JSON
      return "\"" + str.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }

    // Helper method to convert string array to proper JSON array
    private String toJsonArray(String[] array) {
      if (array == null || array.length == 0) return "[]";
      StringBuilder sb = new StringBuilder("[");
      for (int i = 0; i < array.length; i++) {
        if (i > 0) sb.append(", ");
        sb.append(quoteString(array[i]));
      }
      sb.append("]");
      return sb.toString();
    }

    // Enhanced method to validate JSON before returning
    private String validateAndFixJson(String jsonStr) {
      try {
        // Try to parse as JSON to validate
        new ObjectMapper().readTree(jsonStr);
        return jsonStr;
      } catch (Exception e) {
        // If invalid, use JsonSanitizer to fix it
        return dev.demo.jobboard.orchestrator.util.JsonSanitizer.sanitizeJson(jsonStr);
      }
    }
  }
}
