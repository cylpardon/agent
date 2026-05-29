package com.core.agent.service;

import com.core.agent.model.ToolDefinition;
import com.core.agent.tool.Tool;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class ToolRegistryTest {

    @Test
    void shouldRegisterTool() {
        Tool mockTool = new Tool() {
            @Override
            public String getName() {
                return "test";
            }

            @Override
            public ToolDefinition getDefinition() {
                return new ToolDefinition("test", "A test tool", Map.of("type", "object"));
            }

            @Override
            public String execute(Map<String, Object> input) {
                return "result: " + input.get("key");
            }
        };

        ToolRegistry registry = new ToolRegistry(List.of(mockTool));

        assertThat(registry.getToolDefinitions()).hasSize(1);
        assertThat(registry.getToolDefinitions().get(0).getName()).isEqualTo("test");
        assertThat(registry.execute("test", Map.of("key", "value"))).isEqualTo("result: value");
    }

    @Test
    void shouldReturnErrorForUnknownTool() {
        ToolRegistry registry = new ToolRegistry(List.of());
        String result = registry.execute("unknown", Map.of());
        assertThat(result).startsWith("Error: Unknown tool");
    }

    @Test
    void shouldReturnEmptyDefinitions() {
        ToolRegistry registry = new ToolRegistry(List.of());
        assertThat(registry.getToolDefinitions()).isEmpty();
    }
}
