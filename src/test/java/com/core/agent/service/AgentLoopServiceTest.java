package com.core.agent.service;

import com.core.agent.model.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * Tests for the Agent Loop — validates behaviors described in the s01 tutorial.
 *
 * Key assertions from the Python reference (s01_agent_loop.py):
 *   1. assistant message MUST be written back to messages (否则上下文会断掉)
 *   2. tool_result MUST be written back to messages (否则模型看不到真实结果)
 *   3. tool_use_id MUST be bound to each result (否则模型分不清对应关系)
 *   4. Loop continues while stop_reason == "tool_use"
 *   5. messages is the model's working context, not a chat log
 */
@ExtendWith(MockitoExtension.class)
class AgentLoopServiceTest {

    @Mock
    private LLMClient llmClient;

    @Mock
    private ToolRegistry toolRegistry;

    @Mock
    private com.core.agent.tool.TodoTool todoTool;

    @Mock
    private SkillRegistry skillRegistry;

    @Mock
    private ContextCompressor compressor;

    @Mock
    private BackgroundManager backgroundManager;

    @Mock
    private com.core.agent.hook.HookManager hookManager;

    @Mock
    private com.core.agent.memory.MemoryManager memoryManager;

    @Mock
    private com.core.agent.prompt.SystemPromptBuilder promptBuilder;

    @Mock
    private OutputManager outputManager;

    @InjectMocks
    private AgentLoopService agentLoopService;

    @BeforeEach
    void setUp() {
        // Provide a real TodoManager so the nag logic doesn't NPE
        when(todoTool.getManager()).thenReturn(new TodoManager());
        // Hooks return empty list (no blocks) by default
        when(hookManager.fire(any(), any(), any())).thenReturn(java.util.List.of());
        // System prompt via builder (skills + memory are inside the builder now)
        when(promptBuilder.build()).thenReturn("You are an AI coding agent.");
        // Output manager passthrough (no large outputs in tests)
        when(outputManager.wrap(anyString(), anyString())).thenAnswer(inv -> inv.getArgument(1));
    }

    // ─── 1. Simple text reply, no tools ────────────────────────────────

    @Test
    void shouldReturnFinalTextWhenModelRepliesWithoutToolUse() {
        LLMResponse response = new LLMResponse();
        response.setStopReason("end_turn");
        response.setContent(List.of(textBlock("Hello, I can help!")));

        when(llmClient.chat(any(), any(), any(), anyInt())).thenReturn(response);

        AgentResponse result = agentLoopService.run("Hello");

        // Final text extracted from the text block
        assertThat(result.getFinalText()).isEqualTo("Hello, I can help!");
        // Messages: [user, assistant] — exactly 2
        assertThat(result.getMessages()).hasSize(2);
        assertThat(result.getMessages().get(0).getRole()).isEqualTo("user");
        assertThat(result.getMessages().get(1).getRole()).isEqualTo("assistant");
        // Verify LLM was called only once — loop stopped immediately
        verify(llmClient, times(1)).chat(any(), any(), any(), anyInt());
    }

    // ─── 2. Single tool use, then end ──────────────────────────────────

    @Test
    void shouldExecuteToolAndFeedResultBackToModel() {
        // Turn 1: LLM wants to use bash
        LLMResponse turn1 = new LLMResponse();
        turn1.setStopReason("tool_use");
        turn1.setContent(List.of(toolUseBlock("toolu_001", "bash", Map.of("command", "ls"))));

        // Turn 2: LLM returns final text (loop ends)
        LLMResponse turn2 = new LLMResponse();
        turn2.setStopReason("end_turn");
        turn2.setContent(List.of(textBlock("Files: pom.xml, src/")));

        when(llmClient.chat(any(), any(), any(), anyInt())).thenReturn(turn1).thenReturn(turn2);
        when(toolRegistry.getToolDefinitions()).thenReturn(List.of());
        when(toolRegistry.execute("bash", Map.of("command", "ls"))).thenReturn("pom.xml\nsrc/");

        AgentResponse result = agentLoopService.run("List files");

        // Verify final text
        assertThat(result.getFinalText()).isEqualTo("Files: pom.xml, src/");
        // LLM called exactly 2 times
        verify(llmClient, times(2)).chat(any(), any(), any(), anyInt());
        // Messages: [user, assistant(tool_use), user(tool_result), assistant(text)]
        assertThat(result.getMessages()).hasSize(4);
    }

    // ─── 3. tool_use_id is correctly bound to tool_result ──────────────

    @Test
    void shouldBindCorrectToolUseIdToToolResult() {
        LLMResponse turn1 = new LLMResponse();
        turn1.setStopReason("tool_use");
        turn1.setContent(List.of(toolUseBlock("toolu_BIND_ME", "bash", Map.of("command", "pwd"))));

        LLMResponse turn2 = new LLMResponse();
        turn2.setStopReason("end_turn");
        turn2.setContent(List.of(textBlock("/home/user")));

        when(llmClient.chat(any(), any(), any(), anyInt())).thenReturn(turn1).thenReturn(turn2);
        when(toolRegistry.getToolDefinitions()).thenReturn(List.of());
        when(toolRegistry.execute("bash", Map.of("command", "pwd"))).thenReturn("/home/user");

        AgentResponse result = agentLoopService.run("Where am I?");

        // The tool_result message should have content containing the tool_use_id
        Message toolResultMsg = result.getMessages().get(2); // 3rd message: user(tool_result)
        assertThat(toolResultMsg.getRole()).isEqualTo("user");

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> content = (List<Map<String, Object>>) toolResultMsg.getContent();
        assertThat(content).hasSize(1);
        assertThat(content.get(0).get("type")).isEqualTo("tool_result");
        assertThat(content.get(0).get("tool_use_id")).isEqualTo("toolu_BIND_ME");
        assertThat(content.get(0).get("content")).isEqualTo("/home/user");
    }

    // ─── 4. Assistant reply is saved back to messages ──────────────────

    @Test
    void shouldSaveAssistantReplyWithBothTextAndToolUseBlocks() {
        LLMResponse turn1 = new LLMResponse();
        turn1.setStopReason("tool_use");
        // Assistant replies with BOTH text AND a tool_use in one response
        ContentBlock text = textBlock("Let me check that for you.");
        ContentBlock tool = toolUseBlock("toolu_002", "bash", Map.of("command", "cat file.txt"));
        turn1.setContent(List.of(text, tool));

        LLMResponse turn2 = new LLMResponse();
        turn2.setStopReason("end_turn");
        turn2.setContent(List.of(textBlock("File contents: hello world")));

        when(llmClient.chat(any(), any(), any(), anyInt())).thenReturn(turn1).thenReturn(turn2);
        when(toolRegistry.getToolDefinitions()).thenReturn(List.of());
        when(toolRegistry.execute("bash", Map.of("command", "cat file.txt")))
                .thenReturn("hello world");

        AgentResponse result = agentLoopService.run("Read file.txt");

        // Assistant message should contain BOTH text and tool_use blocks
        Message assistantMsg = result.getMessages().get(1);
        assertThat(assistantMsg.getRole()).isEqualTo("assistant");

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> assistantContent = (List<Map<String, Object>>) assistantMsg.getContent();
        assertThat(assistantContent).hasSize(2);
        assertThat(assistantContent.get(0).get("type")).isEqualTo("text");
        assertThat(assistantContent.get(0).get("text")).isEqualTo("Let me check that for you.");
        assertThat(assistantContent.get(1).get("type")).isEqualTo("tool_use");
        assertThat(assistantContent.get(1).get("id")).isEqualTo("toolu_002");

        // Final text should concatenate from both turns (text from turn 1 + text from turn 2)
        assertThat(result.getFinalText()).isEqualTo("File contents: hello world");
    }

    // ─── 5. Multiple sequential tool uses ──────────────────────────────

    @Test
    void shouldHandleMultipleSequentialToolUses() {
        LLMResponse turn1 = new LLMResponse();
        turn1.setStopReason("tool_use");
        turn1.setContent(List.of(toolUseBlock("t1", "bash", Map.of("command", "ls"))));

        LLMResponse turn2 = new LLMResponse();
        turn2.setStopReason("tool_use");
        turn2.setContent(List.of(toolUseBlock("t2", "bash", Map.of("command", "cat build.gradle"))));

        LLMResponse turn3 = new LLMResponse();
        turn3.setStopReason("end_turn");
        turn3.setContent(List.of(textBlock("Build file looks good.")));

        when(llmClient.chat(any(), any(), any(), anyInt()))
                .thenReturn(turn1).thenReturn(turn2).thenReturn(turn3);
        when(toolRegistry.getToolDefinitions()).thenReturn(List.of());
        when(toolRegistry.execute(eq("bash"), any())).thenReturn("ok");

        AgentResponse result = agentLoopService.run("Check the project");

        // 3 LLM calls
        verify(llmClient, times(3)).chat(any(), any(), any(), anyInt());
        // Messages: [user, assistant, user(result), assistant, user(result), assistant]
        assertThat(result.getMessages()).hasSize(6);
        // Final text from turn 3
        assertThat(result.getFinalText()).isEqualTo("Build file looks good.");
    }

    // ─── 6. Messages carry the full working context ────────────────────

    @Test
    void shouldPassFullMessageHistoryToEachLlmCall() {
        LLMResponse turn1 = new LLMResponse();
        turn1.setStopReason("tool_use");
        turn1.setContent(List.of(toolUseBlock("t1", "bash", Map.of("command", "pwd"))));

        LLMResponse turn2 = new LLMResponse();
        turn2.setStopReason("end_turn");
        turn2.setContent(List.of(textBlock("Done.")));

        // Capture snapshots of messages at each LLM call (avoiding the
        // mutable-list-reference problem — the list grows during the loop)
        List<List<Message>> calls = new ArrayList<>();
        when(llmClient.chat(any(), any(), any(), anyInt())).thenAnswer(invocation -> {
            @SuppressWarnings("unchecked")
            List<Message> msgs = invocation.getArgument(0);
            calls.add(new ArrayList<>(msgs)); // snapshot copy
            return calls.size() == 1 ? turn1 : turn2;
        });
        when(toolRegistry.getToolDefinitions()).thenReturn(List.of());
        when(toolRegistry.execute("bash", Map.of("command", "pwd"))).thenReturn("/workspace");

        agentLoopService.run("Where am I?");

        // Called exactly 2 times
        assertThat(calls).hasSize(2);

        // Call 1: only [user] (1 message) — the original prompt
        assertThat(calls.get(0)).hasSize(1);
        assertThat(calls.get(0).get(0).getRole()).isEqualTo("user");

        // Call 2: [user, assistant(tool_use), user(tool_result)] (3 messages)
        // This proves tool results ARE fed back to the model
        assertThat(calls.get(1)).hasSize(3);
        assertThat(calls.get(1).get(0).getRole()).isEqualTo("user");       // original prompt
        assertThat(calls.get(1).get(1).getRole()).isEqualTo("assistant");   // tool_use
        assertThat(calls.get(1).get(2).getRole()).isEqualTo("user");        // tool_result
    }

    // ─── 7. Loop stops on stop_reason != "tool_use" ────────────────────

    @Test
    void shouldStopLoopWhenStopReasonIsNotToolUse() {
        LLMResponse response = new LLMResponse();
        response.setStopReason("end_turn");
        response.setContent(List.of(textBlock("Done")));

        when(llmClient.chat(any(), any(), any(), anyInt())).thenReturn(response);

        agentLoopService.run("Do something");

        // Called exactly once — loop did NOT continue
        verify(llmClient, times(1)).chat(any(), any(), any(), anyInt());
    }

    @Test
    void shouldStopLoopOnEndTurnStopReason() {
        // S11: max_tokens now triggers escalation/recovery, so this test uses end_turn
        LLMResponse response = new LLMResponse();
        response.setStopReason("end_turn");
        response.setContent(List.of(textBlock("Done.")));

        when(llmClient.chat(any(), any(), any(), anyInt())).thenReturn(response);

        AgentResponse result = agentLoopService.run("Explain");

        verify(llmClient, times(1)).chat(any(), any(), any(), anyInt());
        assertThat(result.getFinalText()).isEqualTo("Done.");
    }

    // ─── 8. Stop when stop_reason == "tool_use" but no tool_use blocks ─────

    @Test
    void shouldStopWhenNoResultsEvenIfStopReasonIsToolUse() {
        // Edge case: stop_reason says "tool_use" but content has no tool_use blocks.
        // Python reference: `if not results: return False`
        LLMResponse response = new LLMResponse();
        response.setStopReason("tool_use");
        response.setContent(List.of(textBlock("I don't need any tools for this.")));

        when(llmClient.chat(any(), any(), any(), anyInt())).thenReturn(response);

        AgentResponse result = agentLoopService.run("Simple question");

        // Must stop after one call — no infinite loop
        verify(llmClient, times(1)).chat(any(), any(), any(), anyInt());
        assertThat(result.getFinalText()).isEqualTo("I don't need any tools for this.");
    }

    // ─── 9. 统一入口：问天气 → 自动启动 loop → 调用工具 → 返回结果 ──

    @Test
    void shouldAutoStartLoopAndCallWeatherToolWhenAskedAboutWeather() {
        // ---- Turn 1: LLM 决定先查位置 ----
        LLMResponse turn1 = new LLMResponse();
        turn1.setStopReason("tool_use");
        turn1.setContent(List.of(
                textBlock("让我先查一下你的位置，再获取天气。"),
                toolUseBlock("call_loc", "location", Map.of("query", "auto"))
        ));

        // ---- Turn 2: LLM 拿到位置后查天气 ----
        LLMResponse turn2 = new LLMResponse();
        turn2.setStopReason("tool_use");
        turn2.setContent(List.of(
                textBlock("好的，我知道你在北京了，现在查天气。"),
                toolUseBlock("call_wth", "weather", Map.of("city", "北京"))
        ));

        // ---- Turn 3: LLM 给出最终回答 ----
        LLMResponse turn3 = new LLMResponse();
        turn3.setStopReason("end_turn");
        turn3.setContent(List.of(
                textBlock("北京今天晴，22°C，适合出门！")
        ));

        when(llmClient.chat(any(), any(), any(), anyInt()))
                .thenReturn(turn1).thenReturn(turn2).thenReturn(turn3);
        when(toolRegistry.getToolDefinitions()).thenReturn(List.of());
        when(toolRegistry.execute("location", Map.of("query", "auto")))
                .thenReturn("{\"city\":\"Beijing\",\"country\":\"CN\",\"latitude\":39.9,\"longitude\":116.4}");
        when(toolRegistry.execute("weather", Map.of("city", "北京")))
                .thenReturn("Temperature: 22.0°C\nWeather: Clear sky\nHumidity: 40%");

        // ====== 统一入口：一句话触发整个 agent loop ======
        AgentResponse result = agentLoopService.run("今天天气怎么样？");

        // 自动执行了 3 轮
        verify(llmClient, times(3)).chat(any(), any(), any(), anyInt());
        verify(toolRegistry).execute("location", Map.of("query", "auto"));
        verify(toolRegistry).execute("weather", Map.of("city", "北京"));

        // 最终文本
        assertThat(result.getFinalText()).isEqualTo("北京今天晴，22°C，适合出门！");

        // 完整消息链：user → assistant(2 blocks) → user(tool_result) → assistant(2 blocks) → user(tool_result) → assistant(text)
        assertThat(result.getMessages()).hasSize(6);
        assertThat(result.getMessages().get(0).getRole()).isEqualTo("user");
        assertThat(result.getMessages().get(5).getRole()).isEqualTo("assistant");
    }

    // ─── 10. 统一入口：一步到位的天气查询（LLM 直接用坐标） ──────────

    @Test
    void shouldHandleWeatherQueryWithDirectCoordinates() {
        // LLM 直接知道北京的坐标，一步查天气
        LLMResponse turn1 = new LLMResponse();
        turn1.setStopReason("tool_use");
        turn1.setContent(List.of(
                textBlock("我来查一下天气。"),
                toolUseBlock("call_wth", "weather", Map.of("latitude", 39.9, "longitude", 116.4))
        ));

        LLMResponse turn2 = new LLMResponse();
        turn2.setStopReason("end_turn");
        turn2.setContent(List.of(
                textBlock("当前温度 22.0°C，晴天。")
        ));

        when(llmClient.chat(any(), any(), any(), anyInt())).thenReturn(turn1).thenReturn(turn2);
        when(toolRegistry.getToolDefinitions()).thenReturn(List.of());
        when(toolRegistry.execute(eq("weather"), any()))
                .thenReturn("Temperature: 22.0°C\nWeather: Clear sky");

        // ====== 一句话触发 ======
        AgentResponse result = agentLoopService.run("北京今天天气怎么样？");

        verify(llmClient, times(2)).chat(any(), any(), any(), anyInt());
        verify(toolRegistry).execute(eq("weather"), any());
        assertThat(result.getFinalText()).isEqualTo("当前温度 22.0°C，晴天。");
    }

    // ─── 11. 纯文本回复，不需要工具 ─────────────────────────────────

    @Test
    void shouldAnswerDirectlyWhenNoToolsNeeded() {
        LLMResponse response = new LLMResponse();
        response.setStopReason("end_turn");
        response.setContent(List.of(
                textBlock("你好！我是 AI 助手，有什么可以帮你的？")
        ));

        when(llmClient.chat(any(), any(), any(), anyInt())).thenReturn(response);

        // ====== 一句话触发，不需要工具 ======
        AgentResponse result = agentLoopService.run("你好");

        verify(llmClient, times(1)).chat(any(), any(), any(), anyInt());
        verify(toolRegistry, never()).execute(any(), any());
        assertThat(result.getFinalText()).contains("AI 助手");
        assertThat(result.getMessages()).hasSize(2); // user + assistant
    }

    // ─── helpers ───────────────────────────────────────────────────────

    private ContentBlock textBlock(String text) {
        ContentBlock block = new ContentBlock();
        block.setType("text");
        block.setText(text);
        return block;
    }

    private ContentBlock toolUseBlock(String id, String name, Map<String, Object> input) {
        ContentBlock block = new ContentBlock();
        block.setType("tool_use");
        block.setId(id);
        block.setName(name);
        block.setInput(input);
        return block;
    }
}
