package dev.demo.jobboard.orchestrator.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.util.Properties;

/**
 * Service for managing AI prompts and templates
 */
@Service
public class PromptTemplateService {
    
    private static final Logger log = LoggerFactory.getLogger(PromptTemplateService.class);
    
    private final Properties promptProperties;
    
    public PromptTemplateService() {
        this.promptProperties = new Properties();
        loadPromptTemplates();
    }
    
    private void loadPromptTemplates() {
        try {
            ClassPathResource resource = new ClassPathResource("job-analysis-prompt-template.properties");
            if (resource.exists()) {
                try (InputStream inputStream = resource.getInputStream()) {
                    promptProperties.load(inputStream);
                    log.info("Loaded {} prompt templates", promptProperties.size());
                }
            } else {
                log.warn("Prompt template file not found, using default templates");
                // Set up some default templates
                promptProperties.setProperty("job.analysis.system.prompt", 
                    "You are an expert job analyst and career advisor.");
                promptProperties.setProperty("job.analysis.user.prompt", 
                    "Analyze the job posting: Title: {jobTitle}, Company: {company}, Description: {jobDescription}");
            }
        } catch (IOException e) {
            log.error("Error loading prompt templates", e);
            // Set up some default templates
            promptProperties.setProperty("job.analysis.system.prompt", 
                "You are an expert job analyst and career advisor.");
            promptProperties.setProperty("job.analysis.user.prompt", 
                "Analyze the job posting: Title: {jobTitle}, Company: {company}, Description: {jobDescription}");
        }
    }
    
    public String getSystemPrompt() {
        return promptProperties.getProperty("job.analysis.system.prompt", 
            "You are an expert job analyst and career advisor.");
    }
    
    public String getUserPromptTemplate() {
        return promptProperties.getProperty("job.analysis.user.prompt", 
            "Analyze the job posting: Title: {jobTitle}, Company: {company}, Description: {jobDescription}");
    }
    
    public String formatUserPrompt(String jobTitle, String company, String jobDescription) {
        String template = getUserPromptTemplate();
        return template
            .replace("{jobTitle}", jobTitle != null ? jobTitle : "")
            .replace("{company}", company != null ? company : "")
            .replace("{jobDescription}", jobDescription != null ? jobDescription : "");
    }
}