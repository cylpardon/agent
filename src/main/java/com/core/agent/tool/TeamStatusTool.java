package com.core.agent.tool;

import com.core.agent.model.ToolDefinition;
import com.core.agent.team.TeamManager;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

@Component
public class TeamStatusTool implements Tool {

    private final TeamManager teamManager;

    public TeamStatusTool(TeamManager teamManager) {
        this.teamManager = teamManager;
    }

    @Override public String getName() { return "team_status"; }

    @Override
    public ToolDefinition getDefinition() {
        return new ToolDefinition("team_status",
                "List all teammates and their status (running state, inbox size).",
                Map.of("type", "object", "properties", Map.of(), "required", List.of())
        );
    }

    @Override
    public String execute(Map<String, Object> input) {
        return teamManager.status();
    }
}
