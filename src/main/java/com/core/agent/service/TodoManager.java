package com.core.agent.service;

import com.core.agent.model.PlanItem;
import com.core.agent.model.PlanItem.Status;
import com.core.agent.model.PlanningState;

import java.util.ArrayList;
import java.util.List;

/**
 * State machine that stores the agent's task list.
 * Each call to update() replaces the entire list (not append),
 * so the model always works from a complete picture.
 * <p>
 * Constraints (matching Python reference):
 * - Max 20 items
 * - Only one in_progress at a time
 * - Content is required per item
 * - active_form is optional (present-continuous display label)
 */
public class TodoManager {

    private static final int MAX_ITEMS = 20;

    private final PlanningState state = new PlanningState();

    public PlanningState getState() {
        return state;
    }

    public String update(List<PlanItem> newItems) {
        // Validate
        if (newItems.size() > MAX_ITEMS) {
            return "Error: Max " + MAX_ITEMS + " items allowed, got " + newItems.size();
        }

        long inProgressCount = 0;
        for (int i = 0; i < newItems.size(); i++) {
            PlanItem item = newItems.get(i);
            // Auto-assign id if missing (matching Python: str(i + 1))
            if (item.getId() == null || item.getId().isBlank()) {
                item.setId(String.valueOf(i + 1));
            }
            if (item.getContent() == null || item.getContent().isBlank()) {
                return "Error: Item " + item.getId() + ": content required";
            }
            if (item.getStatus() == null) {
                return "Error: Item " + item.getId() + ": status required (pending, in_progress, completed)";
            }
            if (item.getStatus() == Status.in_progress) {
                inProgressCount++;
            }
        }

        if (inProgressCount > 1) {
            return "Error: Only 1 item can be in_progress at a time, got " + inProgressCount;
        }

        // Replace entire state
        state.setItems(new ArrayList<>(newItems));
        state.resetRoundsSinceUpdate();
        return render();
    }

    public String render() {
        List<PlanItem> items = state.getItems();
        if (items.isEmpty()) {
            return "No todos.";
        }

        StringBuilder sb = new StringBuilder();
        long completed = 0;

        for (PlanItem item : items) {
            String marker = switch (item.getStatus()) {
                case pending -> "[ ]";
                case in_progress -> "[>]";
                case completed -> "[x]";
            };
            sb.append(marker).append(" #").append(item.getId()).append(": ").append(item.getContent());
            // Show active_form in parens if present (friendly display)
            if (item.getActiveForm() != null && !item.getActiveForm().isBlank()) {
                sb.append(" (").append(item.getActiveForm()).append(")");
            }
            sb.append("\n");
            if (item.getStatus() == Status.completed) {
                completed++;
            }
        }

        sb.append("\n(").append(completed).append("/").append(items.size()).append(" completed)");
        return sb.toString();
    }

    public boolean isEmpty() {
        return state.getItems().isEmpty();
    }

    public void reset() {
        state.setItems(new ArrayList<>());
        state.resetRoundsSinceUpdate();
    }
}
