package dev.demo.jobboard.orchestrator.service;

import dev.demo.jobboard.orchestrator.activity.AnalysisActivities;

/**
 * Interface for the Job Analysis Service that will handle AI-powered analysis
 * This will eventually be a standalone service but is implemented here initially
 * for integration with the existing orchestrator
 */
public interface JobAnalysisService {
    
    /**
     * Analyze job description using AI and return structured results
     */
    AnalysisActivities.AnalysisResult analyzeJob(String jobDescription, String jobTitle, String company);
    
    /**
     * Extract structured information from job details
     */
    AnalysisActivities.ParsedJobDetails parseJobDetails(String url);
    
    /**
     * Get the current AI provider being used
     */
    String getProviderName();
}