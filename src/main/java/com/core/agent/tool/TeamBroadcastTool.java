package com.core.agent.tool;

import com.core.agent.model.ToolDefinition;
import com.core.agent.team.TeamManager;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

@Component
public class TeamBroadcastTool implements Tool {

    private final TeamManager teamManager;

    public TeamBroadcastTool(TeamManager teamManager) {
        this.teamManager = teamManager;
    }

    @Override public String getName() { return "team_broadcast"; }

    @Override
    public ToolDefinition getDefinition() {
        return new ToolDefinition("team_broadcast",
                "Broadcast a message to all teammates. Use sparingly — broadcasts are high-cost.",
                Map.of("type", "object", "properties", Map.of(
                        "content", Map.of("type", "string", "description", "Broadcast message content")
                ), "required", List.of("content"))
        );
    }

    @Override
    public String execute(Map<String, Object> input) {
        return teamManager.broadcast("lead", (String) input.get("content"));
    }
}
