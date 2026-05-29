package com.core.agent.tool;

import com.core.agent.model.ToolDefinition;
import com.core.agent.team.TeamManager;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

@Component
public class TeamSpawnTool implements Tool {

    private final TeamManager teamManager;

    public TeamSpawnTool(TeamManager teamManager) {
        this.teamManager = teamManager;
    }

    @Override public String getName() { return "team_spawn"; }

    @Override
    public ToolDefinition getDefinition() {
        return new ToolDefinition("team_spawn",
                "Spawn a new named teammate agent. The teammate runs in its own context " +
                "and can communicate via team_send/team_inbox. Use this to parallelize work.",
                Map.of("type", "object", "properties", Map.of(
                        "name", Map.of("type", "string", "description", "Unique name for the teammate"),
                        "role", Map.of("type", "string", "description", "Role description, e.g. 'code reviewer'"),
                        "task", Map.of("type", "string", "description", "Initial task for the teammate")
                ), "required", List.of("name", "role", "task"))
        );
    }

    @Override
    public String execute(Map<String, Object> input) {
        return teamManager.spawn(
                (String) input.get("name"),
                (String) input.get("role"),
                (String) input.get("task"));
    }
}
