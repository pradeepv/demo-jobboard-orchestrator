package dev.demo.jobboard.orchestrator.config;

import dev.demo.jobboard.orchestrator.mcp.McpClient;
import dev.demo.jobboard.orchestrator.service.JobAnalysisService;
import dev.demo.jobboard.orchestrator.service.impl.JobAnalysisServiceImpl;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class JobAnalysisConfig {

    @Bean
    public JobAnalysisService jobAnalysisService(McpClient mcpClient, ChatModel chatModel) {
        return new JobAnalysisServiceImpl(mcpClient, chatModel);
    }
}