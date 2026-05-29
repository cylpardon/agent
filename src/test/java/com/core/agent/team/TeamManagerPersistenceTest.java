package com.core.agent.team;

import com.core.agent.config.AgentConfig;
import com.core.agent.model.LLMResponse;
import com.core.agent.model.ToolDefinition;
import com.core.agent.service.LLMClient;
import com.core.agent.service.ToolRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

/**
 * Tests for TeamManager persistence layer: config.json + MessageBus WAL.
 */
class TeamManagerPersistenceTest {

    @TempDir
    Path tempDir;

    private AgentConfig agentConfig;

    @BeforeEach
    void setUp() {
        agentConfig = new AgentConfig() {
            @Override
            public String getWorkspace() {
                return tempDir.toString();
            }
        };
    }

    private LLMClient mockLlmClient() {
        LLMClient llm = mock(LLMClient.class);
        // Return a response with null content so runAgentLoop breaks immediately
        when(llm.chat(any(), any())).thenReturn(new LLMResponse());
        return llm;
    }

    // ── 1. spawn persists config ──────────────────────────────────────

    @Test
    void shouldPersistConfigAfterSpawn() throws Exception {
        LLMClient llmClient = mockLlmClient();
        ToolRegistry toolRegistry = mock(ToolRegistry.class);
        when(toolRegistry.getToolDefinitionsExcluding(any())).thenReturn(List.of());

        TeamManager teamManager = new TeamManager(llmClient, agentConfig);
        teamManager.setToolRegistry(toolRegistry);

        // Wait for spawned thread to finish its short loop
        teamManager.spawn("worker", "Data worker", "Do nothing");
        Thread.sleep(500); // give daemon thread time to start and exit

        Path configPath = tempDir.resolve(".team/config.json");
        assertThat(configPath).exists();

        TeamConfig config = TeamConfig.load(configPath);
        List<String> names = config.getTeammates().stream()
                .map(TeamConfig.Member::getName).toList();
        assertThat(names).contains("lead", "worker");
    }

    // ── 2. startup recovery from config.json ──────────────────────────

    @Test
    void shouldRecoverTeammatesFromDiskOnStartup() throws Exception {
        // Pre-create config.json with two teammates
        TeamConfig preConfig = new TeamConfig();
        preConfig.addTeammate(new TeamConfig.Member("lead", "Lead", TeamConfig.Member.Status.idle));
        preConfig.addTeammate(new TeamConfig.Member("worker", "Worker", TeamConfig.Member.Status.idle));
        preConfig.addTeammate(new TeamConfig.Member("reviewer", "Reviewer", TeamConfig.Member.Status.idle));

        Path teamDir = tempDir.resolve(".team");
        Files.createDirectories(teamDir);
        TeamConfig.save(preConfig, teamDir.resolve("config.json"));

        // Create new TeamManager — should recover teammates
        TeamManager teamManager = new TeamManager(mockLlmClient(), agentConfig);

        assertThat(teamManager.getTeammate("lead")).isNotNull();
        assertThat(teamManager.getTeammate("worker")).isNotNull();
        assertThat(teamManager.getTeammate("reviewer")).isNotNull();
        assertThat(teamManager.getTeammate("worker").getRole()).isEqualTo("Worker");
    }

    // ── 3. message replay on recovery ─────────────────────────────────

    @Test
    void shouldReplayMessagesFromFileToMailboxOnRecovery() throws Exception {
        // Pre-create config.json
        TeamConfig preConfig = new TeamConfig();
        preConfig.addTeammate(new TeamConfig.Member("lead", "Lead", TeamConfig.Member.Status.idle));
        preConfig.addTeammate(new TeamConfig.Member("worker", "Worker", TeamConfig.Member.Status.idle));

        Path teamDir = tempDir.resolve(".team");
        Files.createDirectories(teamDir);
        TeamConfig.save(preConfig, teamDir.resolve("config.json"));

        // Write messages directly to the worker's inbox file via MessageBus
        AgentConfig cfg = agentConfig;
        MessageBus bus = new MessageBus(cfg);
        bus.send("lead", "worker", "Message 1", TeamMessage.Type.message);
        bus.send("lead", "worker", "Message 2", TeamMessage.Type.message);
        bus.send("worker", "lead", "Reply", TeamMessage.Type.message);

        // Now create TeamManager — should replay messages into mailboxes
        TeamManager teamManager = new TeamManager(mockLlmClient(), agentConfig);

        // Verify worker's mailbox has messages
        TeamManager.Teammate worker = teamManager.getTeammate("worker");
        assertThat(worker).isNotNull();
        List<TeamMessage> workerMsgs = worker.getMailbox().drainAll();
        assertThat(workerMsgs).hasSize(2);
        assertThat(workerMsgs.get(0).getContent()).isEqualTo("Message 1");
        assertThat(workerMsgs.get(1).getContent()).isEqualTo("Message 2");

        // Verify lead's mailbox has the reply
        TeamManager.Teammate lead = teamManager.getTeammate("lead");
        assertThat(lead).isNotNull();
        List<TeamMessage> leadMsgs = lead.getMailbox().drainAll();
        assertThat(leadMsgs).hasSize(1);
        assertThat(leadMsgs.get(0).getContent()).isEqualTo("Reply");
    }

    // ── 4. shutdown is persisted ──────────────────────────────────────

    @Test
    void shouldNotRecoverShutdownTeammates() throws Exception {
        // Pre-create config with a shutdown teammate
        TeamConfig preConfig = new TeamConfig();
        preConfig.addTeammate(new TeamConfig.Member("lead", "Lead", TeamConfig.Member.Status.idle));
        preConfig.addTeammate(new TeamConfig.Member("worker", "Worker", TeamConfig.Member.Status.idle));
        preConfig.addTeammate(new TeamConfig.Member("closed", "Closed", TeamConfig.Member.Status.shutdown));

        Path teamDir = tempDir.resolve(".team");
        Files.createDirectories(teamDir);
        TeamConfig.save(preConfig, teamDir.resolve("config.json"));

        TeamManager teamManager = new TeamManager(mockLlmClient(), agentConfig);

        assertThat(teamManager.getTeammate("lead")).isNotNull();
        assertThat(teamManager.getTeammate("worker")).isNotNull();
        assertThat(teamManager.getTeammate("closed")).isNull(); // shutdown teammate excluded
    }

    // ── 5. dual-write: send writes to memory AND file ─────────────────

    @Test
    void shouldDualWriteToMemoryAndFile() throws Exception {
        // Pre-create config so we can recover a teammate to send to
        TeamConfig preConfig = new TeamConfig();
        preConfig.addTeammate(new TeamConfig.Member("lead", "Lead", TeamConfig.Member.Status.idle));
        preConfig.addTeammate(new TeamConfig.Member("worker", "Worker", TeamConfig.Member.Status.idle));

        Path teamDir = tempDir.resolve(".team");
        Files.createDirectories(teamDir);
        TeamConfig.save(preConfig, teamDir.resolve("config.json"));

        TeamManager teamManager = new TeamManager(mockLlmClient(), agentConfig);

        // Send a message
        teamManager.send("lead", "worker", "Hello from lead");

        // Verify in-memory mailbox has it
        TeamManager.Teammate worker = teamManager.getTeammate("worker");
        List<TeamMessage> memMsgs = worker.getMailbox().drainAll();
        assertThat(memMsgs).hasSize(1);
        assertThat(memMsgs.get(0).getContent()).isEqualTo("Hello from lead");

        // Verify file also has it (read via MessageBus)
        MessageBus verifyBus = new MessageBus(agentConfig);
        List<TeamMessage> fileMsgs = verifyBus.readInbox("worker");
        assertThat(fileMsgs).hasSize(1);
        assertThat(fileMsgs.get(0).getContent()).isEqualTo("Hello from lead");
        assertThat(fileMsgs.get(0).getFrom()).isEqualTo("lead");
    }

    // ── 6. config is saved on recovery even with no extra teammates ────

    @Test
    void shouldHandleEmptyConfigFile() throws Exception {
        Path teamDir = tempDir.resolve(".team");
        Files.createDirectories(teamDir);

        // Write empty config
        TeamConfig emptyConfig = new TeamConfig();
        TeamConfig.save(emptyConfig, teamDir.resolve("config.json"));

        // Should not throw
        TeamManager teamManager = new TeamManager(mockLlmClient(), agentConfig);
        assertThat(teamManager.getTeammate("lead")).isNotNull();
    }

    // ── 7. requestShutdown persists RequestRecord to file ────────────

    @Test
    void shouldPersistRequestRecordAfterShutdownRequest() throws Exception {
        // Pre-create config with worker
        TeamConfig preConfig = new TeamConfig();
        preConfig.addTeammate(new TeamConfig.Member("lead", "Lead", TeamConfig.Member.Status.idle));
        preConfig.addTeammate(new TeamConfig.Member("worker", "Worker", TeamConfig.Member.Status.idle));

        Path teamDir = tempDir.resolve(".team");
        Files.createDirectories(teamDir);
        TeamConfig.save(preConfig, teamDir.resolve("config.json"));

        TeamManager teamManager = new TeamManager(mockLlmClient(), agentConfig);
        teamManager.requestShutdown("worker");

        // Verify .team/requests/{id}.json exists
        Path requestsDir = tempDir.resolve(".team/requests");
        assertThat(requestsDir).isDirectory();
        var files = Files.list(requestsDir).toList();
        assertThat(files).hasSize(1);

        RequestRecord record = RequestRecord.load(files.get(0));
        assertThat(record.getKind()).isEqualTo(RequestRecord.Kind.shutdown);
        assertThat(record.getFrom()).isEqualTo("lead");
        assertThat(record.getTo()).isEqualTo("worker");
        assertThat(record.getStatus()).isEqualTo(RequestRecord.Status.pending);
    }

    // ── 8. requestPlanApproval persists RequestRecord with payload ────

    @Test
    void shouldPersistRequestRecordAfterPlanApprovalRequest() throws Exception {
        // Pre-create config with lead
        TeamConfig preConfig = new TeamConfig();
        preConfig.addTeammate(new TeamConfig.Member("lead", "Lead", TeamConfig.Member.Status.idle));
        preConfig.addTeammate(new TeamConfig.Member("worker", "Worker", TeamConfig.Member.Status.idle));

        Path teamDir = tempDir.resolve(".team");
        Files.createDirectories(teamDir);
        TeamConfig.save(preConfig, teamDir.resolve("config.json"));

        TeamManager teamManager = new TeamManager(mockLlmClient(), agentConfig);
        teamManager.requestPlanApproval("worker", "Build a new API endpoint");

        // Verify file exists with payload containing plan text
        Path requestsDir = tempDir.resolve(".team/requests");
        var files = Files.list(requestsDir).toList();
        assertThat(files).hasSize(1);

        RequestRecord record = RequestRecord.load(files.get(0));
        assertThat(record.getKind()).isEqualTo(RequestRecord.Kind.plan);
        assertThat(record.getFrom()).isEqualTo("worker");
        assertThat(record.getTo()).isEqualTo("lead");
        assertThat(record.getPayload()).isEqualTo("Build a new API endpoint");
        assertThat(record.getStatus()).isEqualTo(RequestRecord.Status.pending);
    }

    // ── 9. recover pending request from disk ──────────────────────────

    @Test
    void shouldRecoverPendingRequestFromDisk() throws Exception {
        // Pre-create config
        TeamConfig preConfig = new TeamConfig();
        preConfig.addTeammate(new TeamConfig.Member("lead", "Lead", TeamConfig.Member.Status.idle));
        preConfig.addTeammate(new TeamConfig.Member("worker", "Worker", TeamConfig.Member.Status.idle));

        Path teamDir = tempDir.resolve(".team");
        Files.createDirectories(teamDir);
        TeamConfig.save(preConfig, teamDir.resolve("config.json"));

        // Pre-create a pending request record
        Path requestsDir = tempDir.resolve(".team/requests");
        Files.createDirectories(requestsDir);
        RequestRecord record = new RequestRecord("req-abc", RequestRecord.Kind.plan,
                "worker", "lead", "My plan text");
        RequestRecord.save(record, requestsDir.resolve("req-abc.json"));

        // Create TeamManager — should recover the request
        TeamManager teamManager = new TeamManager(mockLlmClient(), agentConfig);
        String pending = teamManager.pendingRequests();
        assertThat(pending).contains("req-abc").contains("plan");
    }

    // ── 10. approve updates file status and clears from pending ───────

    @Test
    void shouldApproveChangeStatusInFileAndClearFromPending() throws Exception {
        // Pre-create config with lead and worker
        TeamConfig preConfig = new TeamConfig();
        preConfig.addTeammate(new TeamConfig.Member("lead", "Lead", TeamConfig.Member.Status.idle));
        preConfig.addTeammate(new TeamConfig.Member("worker", "Worker", TeamConfig.Member.Status.idle));

        Path teamDir = tempDir.resolve(".team");
        Files.createDirectories(teamDir);
        TeamConfig.save(preConfig, teamDir.resolve("config.json"));

        // Pre-create a pending plan request record
        Path requestsDir = tempDir.resolve(".team/requests");
        Files.createDirectories(requestsDir);
        RequestRecord record = new RequestRecord("req-xyz", RequestRecord.Kind.plan,
                "worker", "lead", "Plan text");
        RequestRecord.save(record, requestsDir.resolve("req-xyz.json"));

        // Create TeamManager — should recover the request
        TeamManager teamManager = new TeamManager(mockLlmClient(), agentConfig);

        // Approve the request
        String result = teamManager.approve("req-xyz", true);
        assertThat(result).contains("Approved").contains("req-xyz");

        // File should have status approved
        RequestRecord updated = RequestRecord.load(requestsDir.resolve("req-xyz.json"));
        assertThat(updated.getStatus()).isEqualTo(RequestRecord.Status.approved);

        // pendingRequests should not list it
        assertThat(teamManager.pendingRequests()).doesNotContain("req-xyz");
    }
}
