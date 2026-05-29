package com.core.agent.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestTemplate;

import java.nio.file.Path;

@Configuration
public class AgentConfig {

    @Value("${agent.workspace:${user.dir}}")
    private String workspace;

    @Bean
    public RestTemplate restTemplate() {
        return new RestTemplate();
    }

    /**
     * Resolve and validate a path — never trust the model's input.
     * Ensures the resolved path stays within the workspace directory.
     */
    public Path safePath(String relativePath) {
        String ws = workspace != null ? workspace : System.getProperty("user.dir");
        Path workspaceDir = Path.of(ws).toAbsolutePath().normalize();
        Path resolved = workspaceDir.resolve(relativePath).normalize();
        if (!resolved.startsWith(workspaceDir)) {
            throw new SecurityException("Path escapes workspace: " + relativePath);
        }
        return resolved;
    }

    public String getWorkspace() {
        return workspace != null ? workspace : System.getProperty("user.dir");
    }
}
