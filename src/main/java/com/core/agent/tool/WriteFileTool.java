package com.core.agent.tool;

import com.core.agent.config.AgentConfig;
import com.core.agent.model.ToolDefinition;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

@Component
public class WriteFileTool implements Tool {

    private final AgentConfig config;

    public WriteFileTool(AgentConfig config) {
        this.config = config;
    }

    @Override
    public String getName() {
        return "write_file";
    }

    @Override
    public ToolDefinition getDefinition() {
        return new ToolDefinition(
                "write_file",
                "Write content to a file, creating or overwriting it. Use this to create new files or rewrite existing ones.",
                Map.of(
                        "type", "object",
                        "properties", Map.of(
                                "path", Map.of(
                                        "type", "string",
                                        "description", "Path to the file to write (relative to workspace)"
                                ),
                                "content", Map.of(
                                        "type", "string",
                                        "description", "Content to write to the file"
                                )
                        ),
                        "required", List.of("path", "content")
                )
        );
    }

    @Override
    public String execute(Map<String, Object> input) {
        String pathStr = (String) input.get("path");
        String content = (String) input.get("content");
        if (pathStr == null || pathStr.isBlank()) {
            return "Error: path is required";
        }
        if (content == null) {
            return "Error: content is required";
        }

        try {
            Path filePath = config.safePath(pathStr);
            // Ensure parent directories exist
            Path parent = filePath.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            Files.writeString(filePath, content);
            return "Successfully wrote " + content.length() + " chars to " + pathStr;
        } catch (SecurityException e) {
            return "Error: " + e.getMessage();
        } catch (IOException e) {
            return "Error writing file: " + e.getMessage();
        }
    }
}
