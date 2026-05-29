package com.core.agent.tool;

import com.core.agent.model.PlanItem;
import com.core.agent.model.ToolDefinition;
import com.core.agent.service.TodoManager;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Component
public class TodoTool implements Tool {

    // Per-run state — AgentLoopService calls initSession() / clearSession()
    private final ThreadLocal<TodoManager> currentManager = new ThreadLocal<>();

    public void initSession() {
        currentManager.set(new TodoManager());
    }

    public void clearSession() {
        currentManager.remove();
    }

    public TodoManager getManager() {
        return currentManager.get();
    }

    @Override
    public String getName() {
        return "todo";
    }

    @Override
    public ToolDefinition getDefinition() {
        return new ToolDefinition(
                "todo",
                "Update the task list. Each call replaces the ENTIRE list. " +
                "Use this to plan your work and track progress. " +
                "Each item must have 'content' (string) and 'status' (one of: pending, in_progress, completed). " +
                "Optional 'id' (string), optional 'active_form' (string, present-continuous label). " +
                "Only ONE item can be in_progress at a time. Max 20 items.",
                Map.of(
                        "type", "object",
                        "properties", Map.of(
                                "items", Map.of(
                                        "type", "array",
                                        "description", "The complete task list",
                                        "items", Map.of(
                                                "type", "object",
                                                "properties", Map.of(
                                                        "id", Map.of(
                                                                "type", "string",
                                                                "description", "Task identifier (optional, auto-assigned)"
                                                        ),
                                                        "content", Map.of(
                                                                "type", "string",
                                                                "description", "Task description — what to do"
                                                        ),
                                                        "status", Map.of(
                                                                "type", "string",
                                                                "enum", List.of("pending", "in_progress", "completed"),
                                                                "description", "Task status: pending, in_progress, or completed"
                                                        ),
                                                        "active_form", Map.of(
                                                                "type", "string",
                                                                "description", "Optional present-continuous label, e.g. 'Reading file'"
                                                        )
                                                ),
                                                "required", List.of("content", "status")
                                        )
                                )
                        ),
                        "required", List.of("items")
                )
        );
    }

    @Override
    @SuppressWarnings("unchecked")
    public String execute(Map<String, Object> input) {
        TodoManager manager = currentManager.get();
        if (manager == null) {
            return "Error: Todo session not initialized";
        }

        Object itemsObj = input.get("items");
        if (!(itemsObj instanceof List)) {
            return "Error: 'items' must be an array";
        }

        List<Map<String, Object>> rawItems = (List<Map<String, Object>>) itemsObj;
        List<PlanItem> items = new ArrayList<>();

        for (Map<String, Object> raw : rawItems) {
            PlanItem item = new PlanItem();
            item.setId((String) raw.get("id"));
            item.setContent((String) raw.get("content"));
            item.setActiveForm((String) raw.get("active_form"));
            String statusStr = (String) raw.get("status");
            if (statusStr != null) {
                try {
                    item.setStatus(PlanItem.Status.valueOf(statusStr));
                } catch (IllegalArgumentException e) {
                    return "Error: Invalid status '" + statusStr + "'. Use: pending, in_progress, completed";
                }
            }
            items.add(item);
        }

        return manager.update(items);
    }
}
