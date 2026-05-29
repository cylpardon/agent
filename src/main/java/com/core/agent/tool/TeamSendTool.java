package com.core.agent.tool;

import com.core.agent.model.ToolDefinition;
import com.core.agent.team.TeamManager;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

@Component
public class TeamSendTool implements Tool {

    private final TeamManager teamManager;

    public TeamSendTool(TeamManager teamManager) {
        this.teamManager = teamManager;
    }

    @Override public String getName() { return "team_send"; }

    @Override
    public ToolDefinition getDefinition() {
        return new ToolDefinition("team_send",
                "Send a message to a teammate. Use this to assign work, share results, or coordinate.",
                Map.of("type", "object", "properties", Map.of(
                        "to", Map.of("type", "string", "description", "Teammate name to send to"),
                        "content", Map.of("type", "string", "description", "Message content")
                ), "required", List.of("to", "content"))
        );
    }

    @Override
    public String execute(Map<String, Object> input) {
        return teamManager.send("lead", (String) input.get("to"), (String) input.get("content"));
    }
}
