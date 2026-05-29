package com.core.agent.tool;

import com.core.agent.model.ToolDefinition;
import com.core.agent.service.TaskFileManager;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Component
public class TaskCreateTool implements Tool {

    private final TaskFileManager taskManager;

    public TaskCreateTool(TaskFileManager taskManager) {
        this.taskManager = taskManager;
    }

    @Override
    public String getName() { return "task_create"; }

    @Override
    @SuppressWarnings("unchecked")
    public ToolDefinition getDefinition() {
        return new ToolDefinition("task_create",
                "Create a new persistent task. " +
                "The task is saved to disk and survives context compression. " +
                "Use this to build a task graph with dependencies.",
                Map.of("type", "object", "properties", Map.of(
                        "subject", Map.of("type", "string", "description", "Short task title"),
                        "description", Map.of("type", "string", "description", "Detailed task description (optional)"),
                        "blockedBy", Map.of("type", "array", "description", "List of task IDs this task depends on",
                                "items", Map.of("type", "integer"))
                ), "required", List.of("subject"))
        );
    }

    @Override
    @SuppressWarnings("unchecked")
    public String execute(Map<String, Object> input) {
        String subject = (String) input.get("subject");
        if (subject == null || subject.isBlank()) return "Error: subject is required";

        String description = (String) input.get("description");
        List<Integer> blockedBy = new ArrayList<>();
        Object blockedObj = input.get("blockedBy");
        if (blockedObj instanceof List) {
            for (Object id : (List<Object>) blockedObj) {
                if (id instanceof Number n) blockedBy.add(n.intValue());
            }
        }

        var task = taskManager.create(subject, description, blockedBy);
        return "Created task #" + task.getId() + ": " + task.getSubject();
    }
}
