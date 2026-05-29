package com.core.agent.service;

import com.core.agent.model.ToolDefinition;
import com.core.agent.tool.Tool;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Component
public class ToolRegistry {

    private final Map<String, Tool> tools = new LinkedHashMap<>();

    public ToolRegistry(List<Tool> toolList) {
        for (Tool tool : toolList) {
            tools.put(tool.getName(), tool);
        }
    }

    public String execute(String toolName, Map<String, Object> input) {
        Tool tool = tools.get(toolName);
        if (tool == null) {
            return "Error: Unknown tool: " + toolName;
        }
        return tool.execute(input);
    }

    public Tool getTool(String name) {
        return tools.get(name);
    }

    public List<ToolDefinition> getToolDefinitions() {
        List<ToolDefinition> definitions = new ArrayList<>();
        for (Tool tool : tools.values()) {
            definitions.add(tool.getDefinition());
        }
        return definitions;
    }

    public List<ToolDefinition> getToolDefinitionsExcluding(String... excludeNames) {
        List<String> excluded = List.of(excludeNames);
        List<ToolDefinition> definitions = new ArrayList<>();
        for (Tool tool : tools.values()) {
            if (!excluded.contains(tool.getName())) {
                definitions.add(tool.getDefinition());
            }
        }
        return definitions;
    }
}
