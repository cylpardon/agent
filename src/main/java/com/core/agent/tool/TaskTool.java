package com.core.agent.tool;

import com.core.agent.model.ToolDefinition;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;

/**
 * Task tool — spawns a sub-agent with an isolated context.
 * Matches Python S04: the parent delegates a sub-task to a child agent loop.
 * <p>
 * Uses a {@link Function} reference to break the circular dependency
 * between TaskTool (in ToolRegistry) and AgentLoopService (which runs sub-agents).
 */
@Component
public class TaskTool implements Tool {

    private final AtomicReference<Function<String, String>> subAgentRunner = new AtomicReference<>();

    public void setSubAgentRunner(Function<String, String> runner) {
        this.subAgentRunner.set(runner);
    }

    @Override
    public String getName() {
        return "task";
    }

    @Override
    public ToolDefinition getDefinition() {
        return new ToolDefinition(
                "task",
                "Launch a sub-agent to handle a complex task autonomously. " +
                "The sub-agent works in an isolated context and returns a single result. " +
                "Use this to delegate work without polluting the main conversation.",
                Map.of(
                        "type", "object",
                        "properties", Map.of(
                                "prompt", Map.of(
                                        "type", "string",
                                        "description", "The task for the sub-agent to complete"
                                )
                        ),
                        "required", List.of("prompt")
                )
        );
    }

    @Override
    public String execute(Map<String, Object> input) {
        Function<String, String> runner = subAgentRunner.get();
        if (runner == null) {
            return "Error: Sub-agent runner not configured";
        }

        String prompt = (String) input.get("prompt");
        if (prompt == null || prompt.isBlank()) {
            return "Error: prompt is required";
        }

        return runner.apply(prompt);
    }
}
