package com.core.agent.tool;

import com.core.agent.model.PersistentTask;
import com.core.agent.model.ToolDefinition;
import com.core.agent.service.TaskFileManager;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

@Component
public class TaskGetTool implements Tool {

    private final TaskFileManager taskManager;

    public TaskGetTool(TaskFileManager taskManager) {
        this.taskManager = taskManager;
    }

    @Override
    public String getName() { return "task_get"; }

    @Override
    public ToolDefinition getDefinition() {
        return new ToolDefinition("task_get",
                "Get detailed information about a specific persistent task.",
                Map.of("type", "object", "properties", Map.of(
                        "taskId", Map.of("type", "integer", "description", "Task ID to look up")
                ), "required", List.of("taskId"))
        );
    }

    @Override
    public String execute(Map<String, Object> input) {
        int taskId = -1;
        Object idObj = input.get("taskId");
        if (idObj instanceof Number n) taskId = n.intValue();

        if (taskId < 0) return "Error: taskId is required";

        PersistentTask task = taskManager.get(taskId);
        if (task == null) return "Task #" + taskId + " not found.";

        return taskManager.renderOne(taskId);
    }
}
