package com.core.agent.tool;

import com.core.agent.model.ToolDefinition;
import com.core.agent.team.TeamManager;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

@Component
public class TeamInboxTool implements Tool {

    private final TeamManager teamManager;

    public TeamInboxTool(TeamManager teamManager) {
        this.teamManager = teamManager;
    }

    @Override public String getName() { return "team_inbox"; }

    @Override
    public ToolDefinition getDefinition() {
        return new ToolDefinition("team_inbox",
                "Check your inbox for messages from teammates. Returns all pending messages.",
                Map.of("type", "object", "properties", Map.of(), "required", List.of())
        );
    }

    @Override
    public String execute(Map<String, Object> input) {
        return teamManager.checkInbox("lead");
    }
}
