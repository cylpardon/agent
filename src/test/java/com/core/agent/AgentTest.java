package com.core.agent;

import com.core.agent.model.*;
import com.core.agent.memory.MemoryManager;
import com.core.agent.prompt.SystemPromptBuilder;
import com.core.agent.service.AgentLoopService;
import com.core.agent.service.BackgroundManager;
import com.core.agent.service.ContextCompressor;
import com.core.agent.service.LLMClient;
import com.core.agent.service.OutputManager;
import com.core.agent.service.SkillRegistry;
import com.core.agent.service.TaskFileManager;
import com.core.agent.service.ToolRegistry;
import com.core.agent.tool.BackgroundKillTool;
import com.core.agent.tool.BackgroundRunTool;
import com.core.agent.tool.BackgroundStatusTool;
import com.core.agent.tool.BashTool;
import com.core.agent.tool.CompactTool;
import com.core.agent.tool.EditFileTool;
import com.core.agent.tool.LoadSkillTool;
import com.core.agent.tool.LocationTool;
import com.core.agent.tool.MemorySaveTool;
import com.core.agent.tool.ReadFileTool;
import com.core.agent.tool.TaskCreateTool;
import com.core.agent.tool.TaskGetTool;
import com.core.agent.tool.TaskListTool;
import com.core.agent.tool.TaskTool;
import com.core.agent.tool.TaskUpdateTool;
import com.core.agent.tool.TodoTool;
import com.core.agent.hook.HookManager;
import com.core.agent.team.TeamManager;
import com.core.agent.tool.TeamApproveTool;
import com.core.agent.tool.TeamBroadcastTool;
import com.core.agent.tool.TeamInboxTool;
import com.core.agent.tool.TeamPendingTool;
import com.core.agent.tool.TeamSendTool;
import com.core.agent.tool.TeamSpawnTool;
import com.core.agent.tool.TeamStatusTool;
import com.core.agent.tool.WeatherTool;
import com.core.agent.tool.WriteFileTool;
import com.core.agent.config.AgentConfig;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestTemplate;

import java.util.List;

import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Agent 统一入口集成测试 —— 用真实 LLM API 验证 while(true) 循环。
 *
 * 要求环境变量: ANTHROPIC_API_KEY (DeepSeek API Key)
 * 如果没有设置，测试自动跳过。
 */
class AgentTest {

    private AgentLoopService agentLoopService;

    @BeforeEach
    void setUp() {
        String apiKey = "sk-b7f30ccbfa22414b86de2cea6b399690";
        String baseUrl = "https://api.deepseek.com/anthropic";
        String model =  "deepseek-v4-pro[1m]";

        // 没有 API Key 就跳过集成测试
        assumeTrue(apiKey != null && !apiKey.isBlank(),
                "Skipped: ANTHROPIC_API_KEY not set. This is a live integration test.");

        // 真实 LLM Client
        LLMClient llmClient = new LLMClient(new RestTemplate(), apiKey, baseUrl, model);

        // 真实工具注册表（全部 17 个工具）
        AgentConfig agentConfig = new AgentConfig();
        SkillRegistry skillRegistry = new SkillRegistry(agentConfig);
        skillRegistry.scan(); // manual init (no Spring @PostConstruct in tests)
        ContextCompressor compressor = new ContextCompressor(agentConfig, llmClient);
        TaskFileManager taskFileManager = new TaskFileManager(agentConfig);
        BackgroundManager bgManager = new BackgroundManager();
        HookManager hookManager = new HookManager(agentConfig);
        MemoryManager memoryManager = new MemoryManager(agentConfig);
        SystemPromptBuilder promptBuilder = new SystemPromptBuilder(agentConfig, skillRegistry, memoryManager);
        OutputManager outputManager = new OutputManager(agentConfig);
        TeamManager teamManager = new TeamManager(llmClient, agentConfig);
        TodoTool todoTool = new TodoTool();
        ToolRegistry toolRegistry = new ToolRegistry(List.of(
                new BashTool(),
                new LocationTool(),
                new WeatherTool(),
                new ReadFileTool(agentConfig),
                new WriteFileTool(agentConfig),
                new EditFileTool(agentConfig),
                todoTool,
                new TaskTool(),
                new LoadSkillTool(skillRegistry),
                new CompactTool(),
                new TaskCreateTool(taskFileManager),
                new TaskUpdateTool(taskFileManager),
                new TaskListTool(taskFileManager),
                new TaskGetTool(taskFileManager),
                new BackgroundRunTool(bgManager),
                new BackgroundStatusTool(bgManager),
                new BackgroundKillTool(bgManager),
                new TeamSpawnTool(teamManager),
                new TeamSendTool(teamManager),
                new TeamInboxTool(teamManager),
                new TeamBroadcastTool(teamManager),
                new TeamStatusTool(teamManager),
                new TeamApproveTool(teamManager),
                new TeamPendingTool(teamManager),
                new MemorySaveTool(memoryManager)
        ));

        // Break circular dependency: TeamManager needs ToolRegistry for teammate loops
        teamManager.setToolRegistry(toolRegistry);

        agentLoopService = new AgentLoopService(llmClient, toolRegistry, todoTool, skillRegistry, compressor, bgManager, hookManager, memoryManager, promptBuilder, outputManager);
    }

    // ── 统一入口：一句话 → 自动循环 → 返回 ─────────────────────────

    @Test
    void shouldAutoRunLoopForWeatherQuery() {

        // ====== 一句话触发 while(true) 循环 ======
        AgentResponse result = agentLoopService.run(
                "请问你是谁");

        System.out.println("=== Agent 最终回答 ===");
        System.out.println(result.getFinalText());
        System.out.println("=== 共 " + result.getMessages().size() + " 条消息 ===");
    }

    @Test
    void shouldSaveMemory() {
        AgentResponse result = agentLoopService.run(
                "我是小明，我喜欢吃榴莲和芒果，常用 Java 17 开发。" +
                "请用 memory_save 工具把这些信息保存到记忆系统，topic 用 'user-preference'。");

        System.out.println("=== Agent 回答 ===");
        System.out.println(result.getFinalText());
        assert result.getFinalText() != null && !result.getFinalText().isBlank();
    }

    @Test
    void shouldAnswerSimpleQuestionWithoutTools() {
        AgentResponse result = agentLoopService.run("你好，用一句话介绍你自己");

        assert result.getFinalText() != null && !result.getFinalText().isBlank();
        System.out.println(result.getFinalText());
    }

    @Test
    void shouldUsePersistentTaskSystem() {
        AgentResponse result = agentLoopService.run(
                "请使用 task_create 创建 3 个任务：" +
                "1)「查天气」依赖为空，" +
                "2)「写文件」依赖 1，" +
                "3)「做总结」依赖 2。" +
                "然后用 task_list 列出来，再用 task_update 把 #1 改成 completed，" +
                "最后再用 task_list 确认 #2 是不是自动解锁了。");

        System.out.println("=== Agent 最终回答 ===");
        System.out.println(result.getFinalText());
        System.out.println("=== 共 " + result.getMessages().size() + " 条消息 ===");
        assert result.getFinalText() != null && !result.getFinalText().isBlank();
    }

    @Test
    void shouldUseAgentTeam() {
        AgentResponse result = agentLoopService.run(
                "请用 team_spawn 创建一个名叫 reviewer 的 teammate，角色是代码审查员，" +
                "任务是用 ls 看看当前项目有哪些文件，然后把结果用 team_send 发回给 lead。" +
                "创建后用 team_status 确认 teammate 在运行，然后用 team_inbox 检查是否有回复。");

        System.out.println("=== Agent 最终回答 ===");
        System.out.println(result.getFinalText());
        assert result.getFinalText() != null && !result.getFinalText().isBlank();
    }

    @Test
    void shouldUseTeamProtocol() {
        AgentResponse result = agentLoopService.run(
                "请用 team_spawn 创建一个名叫 worker 的 teammate，" +
                "角色是数据查询员，任务是用 weather 查北京天气。" +
                "创建后告诉 worker：完成工作后请用 team_send 提交 plan_approval_request 请求关闭。" +
                "然后用 team_inbox 检查是否有 plan 审批请求，" +
                "有的话用 team_approve 批准它。");

        System.out.println("=== Agent 最终回答 ===");
        System.out.println(result.getFinalText());
        assert result.getFinalText() != null && !result.getFinalText().isBlank();
    }

    @Test
    void shouldUseBackgroundTask() {
        // Run a slow command in background, check status, wait for result
        AgentResponse result = agentLoopService.run(
                "请用 background_run 在后台执行 'sleep 3 && echo done'，" +
                "然后用 background_status 查看状态，" +
                "如果还在跑就等一下，跑完了告诉我结果。");

        System.out.println("=== Agent 最终回答 ===");
        System.out.println(result.getFinalText());
        assert result.getFinalText() != null && !result.getFinalText().isBlank();
    }

    @Test
    void shouldUseBashToolForFileListing() {
        AgentResponse result = agentLoopService.run("用 ls 列出当前项目目录的文件");

        assert result.getFinalText() != null && !result.getFinalText().isBlank();
        System.out.println("=== 回答（经过了 bash 工具）===");
        System.out.println(result.getFinalText());
    }

    @Test
    void shouldUseSubAgent() {
        AgentResponse result = agentLoopService.run(
                "请使用 task 工具，让子 Agent 去查一下北京今天的天气，子 Agent 完成后你把结果告诉我。");

        System.out.println("=== Agent 最终回答 ===");
        System.out.println(result.getFinalText());
        System.out.println("=== 共 " + result.getMessages().size() + " 条消息 ===");

        assert result.getFinalText() != null && !result.getFinalText().isBlank();
    }
}
