package com.core.agent.tool;

import com.core.agent.model.BackgroundTask;
import com.core.agent.model.ToolDefinition;
import com.core.agent.service.BackgroundManager;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

@Component
public class BackgroundStatusTool implements Tool {

    private final BackgroundManager bgManager;

    public BackgroundStatusTool(BackgroundManager bgManager) {
        this.bgManager = bgManager;
    }

    @Override
    public String getName() { return "background_status"; }

    @Override
    public ToolDefinition getDefinition() {
        return new ToolDefinition("background_status",
                "Check the status of background tasks. " +
                "Pass a task_id to check one task, or omit to list all tasks.",
                Map.of("type", "object", "properties", Map.of(
                        "taskId", Map.of("type", "string", "description", "Specific task ID (optional, omit for all)")
                ), "required", List.of())
        );
    }

    @Override
    public String execute(Map<String, Object> input) {
        String taskId = (String) input.get("taskId");
        if (taskId != null && !taskId.isBlank()) {
            BackgroundTask task = bgManager.getTask(taskId);
            if (task == null) return "Task not found: " + taskId;
            return bgManager.renderStatus(taskId) + "\nResult: " +
                    (task.getResult().isEmpty() ? "(not yet)" : task.getResult());
        }
        return bgManager.renderAll();
    }
}
