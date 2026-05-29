package com.core.agent.tool;

import com.core.agent.model.ToolDefinition;
import com.core.agent.team.TeamManager;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

@Component
public class TeamPendingTool implements Tool {

    private final TeamManager teamManager;

    public TeamPendingTool(TeamManager teamManager) {
        this.teamManager = teamManager;
    }

    @Override public String getName() { return "team_pending"; }

    @Override
    public ToolDefinition getDefinition() {
        return new ToolDefinition("team_pending",
                "List all pending team requests that need lead review " +
                "(shutdown requests and plan approvals).",
                Map.of("type", "object", "properties", Map.of(), "required", List.of())
        );
    }

    @Override
    public String execute(Map<String, Object> input) {
        return teamManager.pendingRequests();
    }
}
