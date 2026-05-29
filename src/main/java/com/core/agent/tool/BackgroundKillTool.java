package com.core.agent.tool;

import com.core.agent.model.ToolDefinition;
import com.core.agent.service.BackgroundManager;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

@Component
public class BackgroundKillTool implements Tool {

    private final BackgroundManager bgManager;

    public BackgroundKillTool(BackgroundManager bgManager) {
        this.bgManager = bgManager;
    }

    @Override
    public String getName() { return "background_kill"; }

    @Override
    public ToolDefinition getDefinition() {
        return new ToolDefinition("background_kill",
                "Kill a running background task by its task ID.",
                Map.of("type", "object", "properties", Map.of(
                        "taskId", Map.of("type", "string", "description", "The task ID to kill")
                ), "required", List.of("taskId"))
        );
    }

    @Override
    public String execute(Map<String, Object> input) {
        String taskId = (String) input.get("taskId");
        if (taskId == null || taskId.isBlank()) return "Error: taskId is required";

        boolean killed = bgManager.kill(taskId);
        return killed ? "Killed task " + taskId : "Task " + taskId + " not found or not running.";
    }
}
