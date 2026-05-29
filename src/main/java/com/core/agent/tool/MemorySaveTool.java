package com.core.agent.tool;

import com.core.agent.memory.MemoryManager;
import com.core.agent.model.ToolDefinition;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

@Component
public class MemorySaveTool implements Tool {

    private final MemoryManager memoryManager;

    public MemorySaveTool(MemoryManager memoryManager) {
        this.memoryManager = memoryManager;
    }

    @Override public String getName() { return "memory_save"; }

    @Override
    public ToolDefinition getDefinition() {
        return new ToolDefinition("memory_save",
                "Save a piece of information to persistent memory so it can be used across sessions. " +
                "Use this to remember user preferences, important decisions, or project-specific knowledge.",
                Map.of("type", "object", "properties", Map.of(
                        "topic", Map.of("type", "string", "description", "Memory topic/category, e.g. 'user-preference', 'project-info', 'tech-decision'"),
                        "content", Map.of("type", "string", "description", "What to remember")
                ), "required", List.of("topic", "content"))
        );
    }

    @Override
    public String execute(Map<String, Object> input) {
        String topic = (String) input.get("topic");
        String content = (String) input.get("content");
        if (topic == null || topic.isBlank()) return "Error: topic is required";
        if (content == null || content.isBlank()) return "Error: content is required";
        return memoryManager.save(topic, content);
    }
}
