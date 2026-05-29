package com.core.agent.tool;

import com.core.agent.model.PersistentTask;
import com.core.agent.model.ToolDefinition;
import com.core.agent.service.TaskFileManager;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Component
public class TaskUpdateTool implements Tool {

    private final TaskFileManager taskManager;

    public TaskUpdateTool(TaskFileManager taskManager) {
        this.taskManager = taskManager;
    }

    @Override
    public String getName() { return "task_update"; }

    @Override
    @SuppressWarnings("unchecked")
    public ToolDefinition getDefinition() {
        return new ToolDefinition("task_update",
                "Update a persistent task's status or dependencies. " +
                "When a task is completed, all tasks blocked by it are automatically unblocked.",
                Map.of("type", "object", "properties", Map.of(
                        "taskId", Map.of("type", "integer", "description", "Task ID to update"),
                        "status", Map.of("type", "string", "enum",
                                List.of("pending", "in_progress", "completed", "deleted"),
                                "description", "New status"),
                        "addBlockedBy", Map.of("type", "array", "description", "Task IDs to add as blockers",
                                "items", Map.of("type", "integer")),
                        "removeBlockedBy", Map.of("type", "array", "description", "Task IDs to remove from blockers",
                                "items", Map.of("type", "integer"))
                ), "required", List.of("taskId"))
        );
    }

    @Override
    @SuppressWarnings("unchecked")
    public String execute(Map<String, Object> input) {
        int taskId = toInt(input.get("taskId"), -1);
        if (taskId < 0) return "Error: taskId is required";

        String status = (String) input.get("status");
        List<Integer> addBlockedBy = toIntList(input.get("addBlockedBy"));
        List<Integer> removeBlockedBy = toIntList(input.get("removeBlockedBy"));

        PersistentTask task = taskManager.update(taskId, status, addBlockedBy, removeBlockedBy);
        if (task == null) return "Error: Task #" + taskId + " not found";

        return "Updated task #" + taskId + ": status=" + task.getStatus();
    }

    private List<Integer> toIntList(Object obj) {
        List<Integer> result = new ArrayList<>();
        if (obj instanceof List) {
            for (Object item : (List<Object>) obj) {
                if (item instanceof Number n) result.add(n.intValue());
            }
        }
        return result;
    }

    private int toInt(Object obj, int defaultVal) {
        if (obj instanceof Number n) return n.intValue();
        return defaultVal;
    }
}
