package dev.demo.jobboard.orchestrator.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.HashMap;
import java.util.Map;

/**
 * Facade utility to invoke analysis without hard-wiring controller to a specific bean.
 * If a real JobAnalysisService is present, it can delegate; otherwise returns a simple summary.
 */
public final class JobAnalysis {
    private static final Logger log = LoggerFactory.getLogger(JobAnalysis.class);

    private JobAnalysis() {}

    public static Map<String, Object> tryAnalyze(Map<String, Object> input) {
        try {
            // If a real service bean exists, you could wire a static holder or context lookup here.
            // For now, return a minimal synthesized result that reflects the input.
            String title = String.valueOf(input.getOrDefault("title", ""));
            String company = String.valueOf(input.getOrDefault("company", ""));
            String description = String.valueOf(input.getOrDefault("description", ""));

            Map<String, Object> out = new HashMap<>();
            out.put("companyInfo", company.isEmpty() ? null : (company + " — analyzed"));
            out.put("salaryRange", null);
            out.put("roleDescription", title.isEmpty() ? null : ("Role: " + title));
            out.put("requirements", new String[]{});
            out.put("techStack", new String[]{});
            out.put("leadershipRole", Boolean.FALSE);
            out.put("softSkills", new String[]{});
            out.put("experienceLevel", null);
            return out;
        } catch (Exception e) {
            log.warn("JobAnalysis.tryAnalyze failed: {}", e.toString());
            return Map.of("error", "analysis_failed");
        }
    }
}

