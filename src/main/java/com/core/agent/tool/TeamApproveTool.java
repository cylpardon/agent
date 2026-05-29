package com.core.agent.tool;

import com.core.agent.model.ToolDefinition;
import com.core.agent.team.TeamManager;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

@Component
public class TeamApproveTool implements Tool {

    private final TeamManager teamManager;

    public TeamApproveTool(TeamManager teamManager) {
        this.teamManager = teamManager;
    }

    @Override public String getName() { return "team_approve"; }

    @Override
    public ToolDefinition getDefinition() {
        return new ToolDefinition("team_approve",
                "Approve or reject a pending team request (shutdown request or plan approval). " +
                "Use team_pending first to see what needs review.",
                Map.of("type", "object", "properties", Map.of(
                        "request_id", Map.of("type", "string", "description", "The request ID to approve/reject"),
                        "approved", Map.of("type", "boolean", "description", "true to approve, false to reject")
                ), "required", List.of("request_id", "approved"))
        );
    }

    @Override
    public String execute(Map<String, Object> input) {
        return teamManager.approve(
                (String) input.get("request_id"),
                !("false".equals(String.valueOf(input.get("approved")))));
    }
}
