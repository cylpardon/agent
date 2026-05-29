package com.core.agent.controller;

import com.core.agent.model.AgentRequest;
import com.core.agent.model.AgentResponse;
import com.core.agent.service.AgentLoopService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

/**
 * 统一入口测试：POST /api/agent/chat
 *
 * 用户一句话（如"今天天气怎么样？"）→ AgentController 收到请求
 * → 交给 AgentLoopService.run() → 自动启动 loop → 调用工具 → 返回最终结果。
 * 整个过程对调用者完全透明，是一个真正的"统一入口"。
 */
class AgentControllerTest {

    private AgentLoopService agentLoopService;
    private AgentController controller;

    @BeforeEach
    void setUp() {
        agentLoopService = mock(AgentLoopService.class);
        controller = new AgentController(agentLoopService);
    }

    // ── 天气场景：一句话触发完整 agent loop ──────────────────────────

    @Test
    void shouldTriggerFullAgentLoopForWeatherQuery() {
        // 模拟 AgentLoopService 内部自动完成了 查位置 → 查天气 → 返回 的完整 loop
        AgentResponse mockResponse = new AgentResponse(
                "北京今天晴，22°C，体感舒适，适合户外活动。",
                List.of()
        );

        when(agentLoopService.run("今天天气怎么样？")).thenReturn(mockResponse);

        // ====== 统一入口：一句话，一个 HTTP 请求 ======
        AgentResponse result = controller.chat(new AgentRequest("今天天气怎么样？"));

        assertThat(result.getFinalText()).contains("22°C");
        assertThat(result.getFinalText()).contains("北京");

        // 验证 service.run() 被精确调用 1 次
        verify(agentLoopService, times(1)).run("今天天气怎么样？");
    }

    // ── 文件操作场景：一句话自动调用 bash ────────────────────────────

    @Test
    void shouldTriggerAgentLoopForFileListing() {
        AgentResponse mockResponse = new AgentResponse(
                "当前目录有 pom.xml, src/, target/ 等文件。",
                List.of()
        );

        when(agentLoopService.run(any())).thenReturn(mockResponse);

        AgentResponse result = controller.chat(new AgentRequest("列出当前目录的文件"));

        assertThat(result.getFinalText()).contains("pom.xml");
        verify(agentLoopService, times(1)).run("列出当前目录的文件");
    }

    // ── 纯文本对话 ──────────────────────────────────────────────────

    @Test
    void shouldHandlePlainConversation() {
        AgentResponse mockResponse = new AgentResponse(
                "你好！有什么可以帮你的？",
                List.of()
        );

        when(agentLoopService.run(any())).thenReturn(mockResponse);

        AgentResponse result = controller.chat(new AgentRequest("你好"));

        assertThat(result.getFinalText()).contains("你好");
        verify(agentLoopService, times(1)).run("你好");
    }

    // ── 多次请求互不影响 ────────────────────────────────────────────

    @Test
    void shouldHandleMultipleRequestsIndependently() {
        when(agentLoopService.run("问题1")).thenReturn(new AgentResponse("答案1", List.of()));
        when(agentLoopService.run("问题2")).thenReturn(new AgentResponse("答案2", List.of()));
        when(agentLoopService.run("问题3")).thenReturn(new AgentResponse("答案3", List.of()));

        assertThat(controller.chat(new AgentRequest("问题1")).getFinalText()).isEqualTo("答案1");
        assertThat(controller.chat(new AgentRequest("问题2")).getFinalText()).isEqualTo("答案2");
        assertThat(controller.chat(new AgentRequest("问题3")).getFinalText()).isEqualTo("答案3");

        verify(agentLoopService, times(3)).run(any());
    }
}
