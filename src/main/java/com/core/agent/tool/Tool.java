package com.core.agent.tool;

import com.core.agent.model.ToolDefinition;

import java.util.Map;

public interface Tool {
    String getName();
    ToolDefinition getDefinition();
    String execute(Map<String, Object> input);
}
