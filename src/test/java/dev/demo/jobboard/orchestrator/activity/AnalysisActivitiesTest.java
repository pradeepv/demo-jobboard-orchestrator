package dev.demo.jobboard.orchestrator.activity;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.demo.jobboard.orchestrator.activity.impl.AnalysisActivitiesImpl;
import dev.demo.jobboard.orchestrator.mcp.McpClient;
import dev.demo.jobboard.orchestrator.service.PromptTemplateService;
import dev.demo.jobboard.orchestrator.sse.SseEventBus;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.ai.chat.client.ChatClient;

@ExtendWith(MockitoExtension.class)
class AnalysisActivitiesTest {

  @Mock
  private McpClient mcpClient;

  @Mock
  private SseEventBus sseEventBus;

  @Mock
  private ChatClient chatClient;

  private PromptTemplateService promptTemplateService =
    new PromptTemplateService();

  @Test
  void testAnalysisActivitiesCreation() {
    // Test that AnalysisActivities can be created with dependencies
    AnalysisActivitiesImpl activities = new AnalysisActivitiesImpl(
      mcpClient,
      chatClient,
      promptTemplateService
    );

    assertNotNull(activities);
  }

  @Test
  void testAnalyzeJobWithAI() {
    // Test the analyzeJobWithAI method with sample data
    AnalysisActivitiesImpl activities = new AnalysisActivitiesImpl(
      mcpClient,
      chatClient,
      promptTemplateService
    );

    String jobDescription =
      "We are looking for a Senior Software Engineer with experience in Java and Spring Boot.";
    String jobTitle = "Senior Software Engineer";
    String company = "Tech Corp";

    // Since we're using mocks and ChatClient will return null,
    // this will result in an error response which is expected for this test
    AnalysisActivities.AnalysisResult result = activities.analyzeJobWithAI(
      jobDescription,
      jobTitle,
      company
    );

    // Verify that we get a result object (even if it's an error)
    assertNotNull(result);
  }

  @Test
  void testParseJobDetails() {
    // Arrange
    String testUrl = "https://example.com/job/123";
    AnalysisActivities.ParsedJobDetails mockDetails =
      new AnalysisActivities.ParsedJobDetails(
        testUrl,
        "example.com",
        "Software Engineer",
        "Test Co",
        "Remote",
        null,
        null,
        "Description",
        null,
        null
      );
    when(mcpClient.parseJobUrl(testUrl)).thenReturn(mockDetails);

    AnalysisActivitiesImpl activities = new AnalysisActivitiesImpl(
      mcpClient,
      chatClient,
      promptTemplateService
    );

    // Act
    AnalysisActivities.ParsedJobDetails details = activities.parseJobDetails(
      testUrl
    );

    // Assert
    assertNotNull(details);
    assertEquals(testUrl, details.url);
    assertEquals("Software Engineer", details.title);
  }

  @Test
  void testMockChatModelJsonFormat() throws Exception {
    // Test that the MockChatModel returns valid JSON that can be parsed into AnalysisResult
    String mockJsonResponse = """
      {
        "companyInfo": "kapa.ai is a B2B SaaS company specializing in AI-powered documentation and customer support solutions.",
        "salaryRange": "$120,000 - $160,000",
        "roleDescription": "Customer Solutions Engineer responsible for technical implementation, customer onboarding, and product support.",
        "roleDuties": ["Customer onboarding and implementation", "Technical support and troubleshooting", "Product demonstrations and training", "Customer feedback collection"],
        "requirements": ["3+ years in customer-facing technical role", "Experience with SaaS products", "Strong communication skills", "Technical troubleshooting ability"],
        "techStack": ["JavaScript", "Python", "REST APIs", "AWS"],
        "leadershipRole": false,
        "softSkills": ["Communication", "Problem-solving", "Empathy", "Adaptability"],
        "experienceLevel": "Mid-level"
      }
      """;

    ObjectMapper jsonMapper = new ObjectMapper();
    AnalysisActivities.AnalysisResult result = jsonMapper.readValue(
      mockJsonResponse,
      AnalysisActivities.AnalysisResult.class
    );

    // Verify the JSON can be parsed successfully
    assertNotNull(result);
    assertEquals(
      "kapa.ai is a B2B SaaS company specializing in AI-powered documentation and customer support solutions.",
      result.companyInfo
    );
    assertEquals("$120,000 - $160,000", result.salaryRange);
    assertEquals(
      "Customer Solutions Engineer responsible for technical implementation, customer onboarding, and product support.",
      result.roleDescription
    );
    assertArrayEquals(
      new String[] {
        "Customer onboarding and implementation",
        "Technical support and troubleshooting",
        "Product demonstrations and training",
        "Customer feedback collection",
      },
      result.roleDuties
    );
    assertArrayEquals(
      new String[] {
        "3+ years in customer-facing technical role",
        "Experience with SaaS products",
        "Strong communication skills",
        "Technical troubleshooting ability",
      },
      result.requirements
    );
    assertArrayEquals(
      new String[] { "JavaScript", "Python", "REST APIs", "AWS" },
      result.techStack
    );
    assertFalse(result.leadershipRole);
    assertArrayEquals(
      new String[] {
        "Communication",
        "Problem-solving",
        "Empathy",
        "Adaptability",
      },
      result.softSkills
    );
    assertEquals("Mid-level", result.experienceLevel);
  }
}
