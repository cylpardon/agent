package com.core.agent.tool;

import com.core.agent.model.ToolDefinition;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Manual compression tool — model can trigger context compression explicitly.
 * Sets a flag that AgentLoopService checks; the actual compression happens in the loop.
 */
@Component
public class CompactTool implements Tool {

    private final AtomicBoolean compactRequested = new AtomicBoolean(false);

    public boolean isCompactRequested() {
        return compactRequested.get();
    }

    public boolean consumeCompactRequest() {
        return compactRequested.getAndSet(false);
    }

    public void reset() {
        compactRequested.set(false);
    }

    @Override
    public String getName() {
        return "compact";
    }

    @Override
    public ToolDefinition getDefinition() {
        return new ToolDefinition(
                "compact",
                "Trigger manual conversation compression. " +
                "Use this when the context is getting too long and you want to summarize " +
                "the conversation so far to free up space. " +
                "Optionally specify what to focus on in the summary.",
                Map.of(
                        "type", "object",
                        "properties", Map.of(
                                "focus", Map.of(
                                        "type", "string",
                                        "description", "What to preserve or focus on in the summary (optional)"
                                )
                        ),
                        "required", List.of()
                )
        );
    }

    @Override
    public String execute(Map<String, Object> input) {
        compactRequested.set(true);
        String focus = (String) input.get("focus");
        if (focus != null && !focus.isBlank()) {
            return "Compression requested with focus: " + focus;
        }
        return "Compression requested. The conversation will be summarized.";
    }
}
