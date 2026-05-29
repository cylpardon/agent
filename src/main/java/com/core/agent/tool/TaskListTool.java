package com.core.agent.tool;

import com.core.agent.model.ToolDefinition;
import com.core.agent.service.TaskFileManager;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

@Component
public class TaskListTool implements Tool {

    private final TaskFileManager taskManager;

    public TaskListTool(TaskFileManager taskManager) {
        this.taskManager = taskManager;
    }

    @Override
    public String getName() { return "task_list"; }

    @Override
    public ToolDefinition getDefinition() {
        return new ToolDefinition("task_list",
                "List all persistent tasks with their status and dependencies. " +
                "Shows completion progress and which tasks are available to start.",
                Map.of("type", "object", "properties", Map.of(), "required", List.of())
        );
    }

    @Override
    public String execute(Map<String, Object> input) {
        return taskManager.renderAll();
    }
}
