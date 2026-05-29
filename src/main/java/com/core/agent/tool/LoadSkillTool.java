package com.core.agent.tool;

import com.core.agent.model.ToolDefinition;
import com.core.agent.service.SkillRegistry;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

/**
 * Load a skill's full body on demand.
 * Matches Python S05: load_skill(name) → skill.body
 */
@Component
public class LoadSkillTool implements Tool {

    private final SkillRegistry skillRegistry;

    public LoadSkillTool(SkillRegistry skillRegistry) {
        this.skillRegistry = skillRegistry;
    }

    @Override
    public String getName() {
        return "load_skill";
    }

    @Override
    public ToolDefinition getDefinition() {
        return new ToolDefinition(
                "load_skill",
                "Load the full instructions for a skill. " +
                "Use this to get detailed guidance before performing a specialized task. " +
                "Available skills are listed in the system prompt.",
                Map.of(
                        "type", "object",
                        "properties", Map.of(
                                "name", Map.of(
                                        "type", "string",
                                        "description", "Name of the skill to load"
                                )
                        ),
                        "required", List.of("name")
                )
        );
    }

    @Override
    public String execute(Map<String, Object> input) {
        String name = (String) input.get("name");
        if (name == null || name.isBlank()) {
            return "Error: name is required. Available: " + skillRegistry.listNames();
        }
        return skillRegistry.load(name);
    }
}
