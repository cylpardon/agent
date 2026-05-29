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
public class ReadFileTool implements Tool {

    private static final int MAX_CHARS = 50000;

    private final AgentConfig config;

    public ReadFileTool(AgentConfig config) {
        this.config = config;
    }

    @Override
    public String getName() {
        return "read_file";
    }

    @Override
    public ToolDefinition getDefinition() {
        return new ToolDefinition(
                "read_file",
                "Read the contents of a file. Use this to inspect files in the workspace.",
                Map.of(
                        "type", "object",
                        "properties", Map.of(
                                "path", Map.of(
                                        "type", "string",
                                        "description", "Path to the file to read (relative to workspace)"
                                ),
                                "limit", Map.of(
                                        "type", "integer",
                                        "description", "Max number of lines to read (optional)"
                                )
                        ),
                        "required", List.of("path")
                )
        );
    }

    @Override
    public String execute(Map<String, Object> input) {
        String pathStr = (String) input.get("path");
        if (pathStr == null || pathStr.isBlank()) {
            return "Error: path is required";
        }

        try {
            Path filePath = config.safePath(pathStr);
            if (!Files.exists(filePath)) {
                return "Error: File not found: " + pathStr;
            }
            if (!Files.isRegularFile(filePath)) {
                return "Error: Not a file: " + pathStr;
            }

            List<String> lines = Files.readAllLines(filePath);
            Object limitObj = input.get("limit");
            if (limitObj instanceof Number limitNum && limitNum.intValue() > 0) {
                lines = lines.subList(0, Math.min(limitNum.intValue(), lines.size()));
            }

            String content = String.join("\n", lines);
            if (content.length() > MAX_CHARS) {
                content = content.substring(0, MAX_CHARS) + "\n... [truncated at " + MAX_CHARS + " chars]";
            }
            return content;
        } catch (SecurityException e) {
            return "Error: " + e.getMessage();
        } catch (IOException e) {
            return "Error reading file: " + e.getMessage();
        }
    }
}
