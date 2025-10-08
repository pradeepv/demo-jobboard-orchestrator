package dev.demo.jobboard.orchestrator.activity;

import dev.demo.jobboard.orchestrator.activity.dto.PostingSummary;
import io.temporal.activity.ActivityInterface;
import io.temporal.activity.ActivityMethod;

@ActivityInterface
public interface AnalysisActivities {

  @ActivityMethod
  ParsedJobDetails parseJobDetails(String url);

  @ActivityMethod
  AnalysisResult analyzeJobWithAI(String jobDescription, String jobTitle, String company);

  // Data class for parsed job details from MCP
  final class ParsedJobDetails {
    public String url;
    public String source;
    public String title;
    public String company;
    public String location;
    public String salary;
    public String team;
    public String description;
    public String[] requirements;
    public String[] techStack;

    public ParsedJobDetails() {}

    public ParsedJobDetails(String url, String source, String title, String company, 
                           String location, String salary, String team, String description,
                           String[] requirements, String[] techStack) {
      this.url = url;
      this.source = source;
      this.title = title;
      this.company = company;
      this.location = location;
      this.salary = salary;
      this.team = team;
      this.description = description;
      this.requirements = requirements;
      this.techStack = techStack;
    }
  }

  // Data class for AI analysis results
  final class AnalysisResult {
    public String companyInfo;
    public String salaryRange;
    public String roleDescription;
    public String[] roleDuties;
    public String[] requirements;
    public String[] techStack;
    public boolean leadershipRole;
    public String[] softSkills;
    public String experienceLevel;

    public AnalysisResult() {}

    public AnalysisResult(String companyInfo, String salaryRange, String roleDescription,
                         String[] roleDuties, String[] requirements, String[] techStack,
                         boolean leadershipRole, String[] softSkills, String experienceLevel) {
      this.companyInfo = companyInfo;
      this.salaryRange = salaryRange;
      this.roleDescription = roleDescription;
      this.roleDuties = roleDuties;
      this.requirements = requirements;
      this.techStack = techStack;
      this.leadershipRole = leadershipRole;
      this.softSkills = softSkills;
      this.experienceLevel = experienceLevel;
    }
  }
}