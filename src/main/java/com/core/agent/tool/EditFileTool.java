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
public class EditFileTool implements Tool {

    private final AgentConfig config;

    public EditFileTool(AgentConfig config) {
        this.config = config;
    }

    @Override
    public String getName() {
        return "edit_file";
    }

    @Override
    public ToolDefinition getDefinition() {
        return new ToolDefinition(
                "edit_file",
                "Edit a file by replacing a specific string with another. " +
                "The 'old_text' must match exactly (including whitespace) and be unique in the file. " +
                "Use read_file first to see the current content.",
                Map.of(
                        "type", "object",
                        "properties", Map.of(
                                "path", Map.of(
                                        "type", "string",
                                        "description", "Path to the file to edit (relative to workspace)"
                                ),
                                "old_text", Map.of(
                                        "type", "string",
                                        "description", "The exact text to find and replace"
                                ),
                                "new_text", Map.of(
                                        "type", "string",
                                        "description", "The replacement text"
                                )
                        ),
                        "required", List.of("path", "old_text", "new_text")
                )
        );
    }

    @Override
    public String execute(Map<String, Object> input) {
        String pathStr = (String) input.get("path");
        String oldText = (String) input.get("old_text");
        String newText = (String) input.get("new_text");

        if (pathStr == null || pathStr.isBlank()) {
            return "Error: path is required";
        }
        if (oldText == null) {
            return "Error: old_text is required";
        }
        if (newText == null) {
            return "Error: new_text is required";
        }

        try {
            Path filePath = config.safePath(pathStr);
            if (!Files.exists(filePath)) {
                return "Error: File not found: " + pathStr;
            }

            String content = Files.readString(filePath);

            // Count occurrences
            int count = 0;
            int idx = 0;
            while ((idx = content.indexOf(oldText, idx)) >= 0) {
                count++;
                idx += oldText.length();
            }

            if (count == 0) {
                return "Error: old_text not found in file";
            }
            if (count > 1) {
                return "Error: old_text appears " + count + " times in the file. It must be unique.";
            }

            String newContent = content.replace(oldText, newText);
            Files.writeString(filePath, newContent);
            return "Successfully edited " + pathStr;
        } catch (SecurityException e) {
            return "Error: " + e.getMessage();
        } catch (IOException e) {
            return "Error editing file: " + e.getMessage();
        }
    }
}
