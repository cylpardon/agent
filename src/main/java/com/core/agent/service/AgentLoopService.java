package com.core.agent.service;

import com.core.agent.hook.HookEvent;
import com.core.agent.hook.HookManager;
import com.core.agent.memory.MemoryManager;
import com.core.agent.model.*;
import com.core.agent.prompt.SystemPromptBuilder;
import com.core.agent.tool.CompactTool;
import com.core.agent.tool.TaskTool;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.*;

@Service
public class AgentLoopService {

    private static final Logger log = LoggerFactory.getLogger(AgentLoopService.class);
    private static final int NAG_THRESHOLD = 3;
    private static final int MAX_SUBAGENT_ROUNDS = 10;
    private static final int MAX_DEPTH = 3;

    private final LLMClient llmClient;
    private final ToolRegistry toolRegistry;
    private final com.core.agent.tool.TodoTool todoTool;
    private final SkillRegistry skillRegistry;
    private final ContextCompressor compressor;
    private final BackgroundManager backgroundManager;
    private final HookManager hookManager;
    private final MemoryManager memoryManager;
    private final SystemPromptBuilder promptBuilder;
    private final OutputManager outputManager;

    // Track recursion depth — sub-agents spawn sub-agents (max 3 deep)
    private final ThreadLocal<Integer> currentDepth = ThreadLocal.withInitial(() -> 0);

    public AgentLoopService(LLMClient llmClient, ToolRegistry toolRegistry,
                            com.core.agent.tool.TodoTool todoTool,
                            SkillRegistry skillRegistry,
                            ContextCompressor compressor,
                            BackgroundManager backgroundManager,
                            HookManager hookManager,
                            MemoryManager memoryManager,
                            SystemPromptBuilder promptBuilder,
                            OutputManager outputManager) {
        this.llmClient = llmClient;
        this.toolRegistry = toolRegistry;
        this.todoTool = todoTool;
        this.skillRegistry = skillRegistry;
        this.compressor = compressor;
        this.backgroundManager = backgroundManager;
        this.hookManager = hookManager;
        this.memoryManager = memoryManager;
        this.promptBuilder = promptBuilder;
        this.outputManager = outputManager;
        wireUpTaskTool();
    }

    /**
     * Wire up TaskTool's sub-agent runner. Called from constructor (tests)
     * AND from @PostConstruct (Spring) to cover both instantiation paths.
     */
    @PostConstruct
    void wireUp() {
        wireUpTaskTool();
    }

    private void wireUpTaskTool() {
        TaskTool taskTool = (TaskTool) toolRegistry.getTool("task");
        if (taskTool != null) {
            taskTool.setSubAgentRunner(this::runSubAgent);
            log.info("TaskTool wired to AgentLoopService");
        }
    }

    public AgentResponse run(String prompt) {
        // Initialize fresh todo session for this run
        todoTool.initSession();
        TodoManager todoManager = todoTool.getManager();

        List<Message> messages = new ArrayList<>();
        messages.add(new Message("user", prompt));

        // ── S10: System prompt via modular builder ──
        String systemStr = promptBuilder.build();

        // ── S11: Error recovery state machine ──
        ErrorRecovery recovery = new ErrorRecovery();

        List<ToolDefinition> tools = toolRegistry.getToolDefinitions();
        String stopReason = "";
        String finalText = "";
        CompactTool compactTool = (CompactTool) toolRegistry.getTool("compact");

        do {
            // ── S11: Max turns guard ──
            recovery.incrementTurn();
            if (recovery.isMaxTurnsReached()) {
                log.warn("Max turns ({}) reached, stopping", recovery.getRecoverySummary());
                finalText = "(Agent stopped: max turns reached)";
                break;
            }

            // ── Layer 1: micro_compact — silently compress old tool results ──
            compressor.microCompact(messages);

            // ── Layer 2: auto_compact — full summarization if over threshold ──
            if (compressor.shouldAutoCompact(messages)) {
                log.info("auto_compact triggered ({} tokens est.)", compressor.estimateTokens(messages));
                compressor.autoCompact(messages);
            }

            // ── S08: drain background task notifications ──
            List<String> bgNotifs = backgroundManager.drainNotifications();
            if (!bgNotifs.isEmpty()) {
                String joined = "<background-results>\n" + String.join("\n\n", bgNotifs) + "\n</background-results>";
                messages.add(new Message("user", joined));
                log.info("Drained {} background notifications", bgNotifs.size());
            }

            // ── LLM call with dynamic max_tokens (S11 escalation) ──
            int maxTokens = recovery.getCurrentMaxTokens();
            log.info("Calling LLM with {} messages and {} tools (system={} chars, max_tokens={})",
                    messages.size(), tools.size(), systemStr != null ? systemStr.length() : 0, maxTokens);

            LLMResponse response;
            try {
                response = llmClient.chat(messages, tools, systemStr, maxTokens);
            } catch (RuntimeException apiError) {
                // ── S11: API error recovery (prompt_too_long → reactive compact) ──
                String errMsg = apiError.getMessage();
                log.warn("LLM API error: {}", errMsg);

                if (errMsg != null && errMsg.contains("prompt") && errMsg.contains("too_long")
                        && recovery.shouldReactiveCompact()) {
                    log.info("ErrorRecovery: prompt too long, attempting reactive compact");
                    recovery.markReactiveCompact();
                    compressor.autoCompact(messages);
                    continue; // retry with compacted context
                }

                if (recovery.isPromptTooLongExhausted()) {
                    finalText = "(Agent stopped: prompt too long, recovery exhausted)";
                    break;
                }

                // Re-throw if unrecoverable
                throw apiError;
            }

            stopReason = response.getStopReason();
            log.info("LLM response stop_reason: {} ({})", stopReason, recovery.getRecoverySummary());

            // ── S11: max_tokens escalation / recovery ──
            if ("max_tokens".equals(stopReason)) {
                if (recovery.shouldEscalateMaxTokens()) {
                    recovery.escalateMaxTokens();
                    log.info("ErrorRecovery: retrying with escalated max_tokens={}", recovery.getCurrentMaxTokens());
                    // Don't save this truncated response — retry immediately with higher limit
                    continue;
                } else if (recovery.shouldInjectContinuation()) {
                    recovery.markContinuationInjected();
                    // Inject continuation prompt to pick up where model left off
                    String continuation = "\n<continuation>Your previous response was cut off. " +
                            "Continue from where you stopped. Do not repeat or apologize. " +
                            "Pick up exactly at the interruption point.</continuation>";
                    // Append continuation to the last assistant message if any
                    if (!messages.isEmpty() && "assistant".equals(messages.get(messages.size() - 1).getRole())) {
                        messages.add(new Message("user", continuation));
                    }
                    log.info("ErrorRecovery: continuation prompt injected");
                    continue;
                } else {
                    log.warn("ErrorRecovery: max_tokens recovery exhausted, accepting truncated output");
                }
            }

            List<Map<String, Object>> assistantContent = new ArrayList<>();
            List<Map<String, Object>> toolResults = new ArrayList<>();
            StringBuilder textContent = new StringBuilder();
            boolean todoCalledThisRound = false;

            if (response.getContent() != null) {
                for (ContentBlock block : response.getContent()) {
                    // Preserve ALL blocks in the assistant message using toMap()
                    // (critical for models with non-standard block types like DeepSeek's "thinking")
                    assistantContent.add(block.toMap());

                    if ("text".equals(block.getType()) && block.getText() != null) {
                        textContent.append(block.getText());
                    } else if ("tool_use".equals(block.getType())) {
                        // ── PreToolUse hook ──
                        List<String> blocks = hookManager.fire(HookEvent.PreToolUse,
                                block.getName(), block.getInput());
                        String result;
                        if (!blocks.isEmpty()) {
                            // Hook blocked the tool
                            result = String.join("\n", blocks);
                            log.info("Tool {} BLOCKED by PreToolUse hook", block.getName());
                        } else {
                            // Execute the tool
                            log.info("Executing tool: {} with input: {}", block.getName(), block.getInput());
                            result = toolRegistry.execute(block.getName(), block.getInput() != null ? block.getInput() : Map.of());
                            // ── Large output: save full to disk, keep preview in context ──
                            result = outputManager.wrap(block.getName(), result);
                            log.info("Tool result ({} chars): {}", result.length(), result.length() > 200 ? result.substring(0, 200) + "..." : result);

                            // ── S11: Tool error retry ──
                            if (result.startsWith("Error:") && recovery.shouldRetryToolError()) {
                                recovery.markToolErrorRetry();
                                result = result + "\n\n[The tool reported an error. You may retry with adjusted parameters or a different approach.]";
                                log.info("ErrorRecovery: tool error feedback added, retry {}/{}",
                                        recovery.getRecoverySummary());
                            }

                            // ── PostToolUse / PostToolUseFailure hook ──
                            if (result.startsWith("Error:")) {
                                hookManager.fire(HookEvent.PostToolUseFailure,
                                        block.getName(), block.getInput());
                            } else {
                                hookManager.fire(HookEvent.PostToolUse,
                                        block.getName(), block.getInput());
                            }
                        }

                        // Add tool result to be sent back as user message
                        Map<String, Object> toolResult = new LinkedHashMap<>();
                        toolResult.put("type", "tool_result");
                        toolResult.put("tool_use_id", block.getId());
                        toolResult.put("content", result);
                        toolResults.add(toolResult);

                        if ("todo".equals(block.getName())) {
                            todoCalledThisRound = true;
                        }
                    }
                }
            }

            // Add assistant message
            messages.add(new Message("assistant", assistantContent));

            // Update final text
            if (!textContent.isEmpty()) {
                finalText = textContent.toString();
            }

            // Nag reminder using PlanningState.roundsSinceUpdate (matches Python's PlanningState)
            PlanningState planningState = todoManager.getState();

            if (!todoCalledThisRound) {
                planningState.incrementRoundsSinceUpdate();
                if (planningState.getRoundsSinceUpdate() >= NAG_THRESHOLD && !toolResults.isEmpty()) {
                    log.info("Injecting nag reminder (rounds since update: {})", planningState.getRoundsSinceUpdate());
                    Map<String, Object> lastResult = toolResults.get(toolResults.size() - 1);
                    lastResult.put("content", lastResult.get("content") +
                            "\n\n<reminder>Update your todos.</reminder>");
                }
            }
            // Note: roundsSinceUpdate is reset inside TodoManager.update() when todo is called

            // Add tool results as a user message (matching Python: results → user message)
            if (!toolResults.isEmpty()) {
                messages.add(new Message("user", toolResults));
            }

            // ── Layer 3: compact tool — manual compression ──
            if (compactTool != null && compactTool.consumeCompactRequest()) {
                log.info("manual compact triggered");
                compressor.autoCompact(messages);
                break; // restart loop with fresh context (matching Python: return after compact)
            }

            // If stop_reason says "tool_use" but no tool results were produced,
            // stop the loop (matching Python: `if not results: return False`)
            if (toolResults.isEmpty()) {
                break;
            }

        } while ("tool_use".equals(stopReason));

        // ── Stop hook ──
        hookManager.fire(HookEvent.Stop, null, null);

        todoTool.clearSession();
        return new AgentResponse(finalText, messages);
    }

    /**
     * Spawn a sub-agent with an independent, clean message context.
     * The sub-agent runs the same agent loop but with restricted tools
     * (no 'task' to prevent infinite recursion, no 'todo' to avoid state pollution).
     *
     * @param prompt The task for the sub-agent
     * @return Final text from the sub-agent
     */
    public String runSubAgent(String prompt) {
        int depth = currentDepth.get();
        if (depth >= MAX_DEPTH) {
            return "Error: Max sub-agent depth (" + MAX_DEPTH + ") exceeded";
        }
        currentDepth.set(depth + 1);

        try {
            // ── SubagentStart hook ──
            hookManager.fire(HookEvent.SubagentStart, "task", Map.of("prompt", prompt));

            log.info("▶ Sub-agent [depth={}] starting with prompt: {}", depth + 1,
                    prompt.length() > 100 ? prompt.substring(0, 100) + "..." : prompt);

            // Fresh messages list — CONTEXT ISOLATION (core S04 concept)
            List<Message> messages = new ArrayList<>();
            String subPrompt = prompt;
            if (!skillRegistry.isEmpty()) {
                subPrompt = "[Available skills]\n" + skillRegistry.listMetadata() + "\n\n---\n\n" + prompt;
            }
            messages.add(new Message("user", subPrompt));

            // Sub-agent tools: everything EXCEPT 'task' (recursion) and 'todo' (state pollution)
            List<ToolDefinition> tools = toolRegistry.getToolDefinitionsExcluding(
                    "task", "todo", "task_create", "task_update", "task_list", "task_get",
                    "team_spawn", "team_send", "team_inbox", "team_broadcast", "team_status",
                    "team_approve", "team_pending");
            log.info("Sub-agent [depth={}] has {} tools available", depth + 1, tools.size());

            String stopReason;
            String finalText = "";
            int round = 0;

            do {
                round++;
                if (round > MAX_SUBAGENT_ROUNDS) {
                    log.warn("Sub-agent [depth={}] hit max rounds ({})", depth + 1, MAX_SUBAGENT_ROUNDS);
                    finalText = "(Sub-agent reached max rounds: " + MAX_SUBAGENT_ROUNDS + ")";
                    break;
                }

                log.info("Sub-agent [depth={}] round {}: Calling LLM with {} messages and {} tools",
                        depth + 1, round, messages.size(), tools.size());

                LLMResponse response = llmClient.chat(messages, tools);
                stopReason = response.getStopReason();
                log.info("Sub-agent [depth={}] round {}: stop_reason={}", depth + 1, round, stopReason);

                List<Map<String, Object>> assistantContent = new ArrayList<>();
                List<Map<String, Object>> toolResults = new ArrayList<>();

                if (response.getContent() != null) {
                    for (ContentBlock block : response.getContent()) {
                        assistantContent.add(block.toMap());

                        if ("text".equals(block.getType()) && block.getText() != null) {
                            finalText = block.getText(); // last text wins
                        } else if ("tool_use".equals(block.getType())) {
                            log.info("Sub-agent [depth={}] executing tool: {}", depth + 1, block.getName());
                            String result = toolRegistry.execute(block.getName(),
                                    block.getInput() != null ? block.getInput() : Map.of());

                            Map<String, Object> toolResult = new LinkedHashMap<>();
                            toolResult.put("type", "tool_result");
                            toolResult.put("tool_use_id", block.getId());
                            toolResult.put("content", result);
                            toolResults.add(toolResult);
                        }
                    }
                }

                // Add assistant message
                messages.add(new Message("assistant", assistantContent));

                // Add tool results
                if (!toolResults.isEmpty()) {
                    messages.add(new Message("user", toolResults));
                }

                // Stop if no tool results (even if stop_reason says tool_use)
                if (toolResults.isEmpty()) {
                    break;
                }

            } while ("tool_use".equals(stopReason));

            // ── SubagentStop hook ──
            hookManager.fire(HookEvent.SubagentStop, "task",
                    Map.of("prompt", prompt, "result", finalText));

            log.info("◀ Sub-agent [depth={}] finished after {} rounds ({} chars)",
                    depth + 1, round, finalText.length());
            return finalText;

        } catch (Exception e) {
            log.error("Sub-agent [depth={}] error: {}", depth + 1, e.getMessage());
            return "Error in sub-agent: " + e.getMessage();
        } finally {
            currentDepth.set(depth);
        }
    }
}
