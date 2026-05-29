package com.core.agent.tool;

import com.core.agent.model.ToolDefinition;
import com.core.agent.service.BackgroundManager;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

@Component
public class BackgroundRunTool implements Tool {

    private final BackgroundManager bgManager;

    public BackgroundRunTool(BackgroundManager bgManager) {
        this.bgManager = bgManager;
    }

    @Override
    public String getName() { return "background_run"; }

    @Override
    public ToolDefinition getDefinition() {
        return new ToolDefinition("background_run",
                "Run a bash command in the background. Returns immediately with a task ID. " +
                "Use this for long-running commands (builds, installs, tests) so they don't block. " +
                "Check results with background_status or wait for automatic notification.",
                Map.of("type", "object", "properties", Map.of(
                        "command", Map.of("type", "string", "description", "The bash command to run in background")
                ), "required", List.of("command"))
        );
    }

    @Override
    public String execute(Map<String, Object> input) {
        String command = (String) input.get("command");
        if (command == null || command.isBlank()) return "Error: command is required";

        String taskId = bgManager.run(command);
        return "Started background task " + taskId + ". Use background_status to check progress.";
    }
}
