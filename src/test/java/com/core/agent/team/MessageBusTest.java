package com.core.agent.team;

import com.core.agent.config.AgentConfig;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tests for MessageBus — file-based JSONL mailbox manager.
 */
class MessageBusTest {

    private MessageBus messageBus;

    @BeforeEach
    void setUp(@TempDir Path tempDir) {
        AgentConfig config = new AgentConfig() {
            @Override
            public String getWorkspace() {
                return tempDir.toString();
            }
        };
        messageBus = new MessageBus(config);
    }

    // ── 1. send + readInbox basics ───────────────────────────────────

    @Test
    void shouldSendAndReadSingleMessage() {
        messageBus.send("lead", "worker", "Hello worker!", TeamMessage.Type.message);

        List<TeamMessage> msgs = messageBus.readInbox("worker");
        assertThat(msgs).hasSize(1);
        TeamMessage msg = msgs.get(0);
        assertThat(msg.getFrom()).isEqualTo("lead");
        assertThat(msg.getTo()).isEqualTo("worker");
        assertThat(msg.getContent()).isEqualTo("Hello worker!");
        assertThat(msg.getType()).isEqualTo(TeamMessage.Type.message);
    }

    @Test
    void shouldSendAndReadMultipleMessages() {
        messageBus.send("lead", "worker", "Message 1", TeamMessage.Type.message);
        messageBus.send("lead", "worker", "Message 2", TeamMessage.Type.message);
        messageBus.send("worker", "lead", "Reply", TeamMessage.Type.message);

        List<TeamMessage> workerMsgs = messageBus.readInbox("worker");
        assertThat(workerMsgs).hasSize(2);
        assertThat(workerMsgs.get(0).getContent()).isEqualTo("Message 1");
        assertThat(workerMsgs.get(1).getContent()).isEqualTo("Message 2");

        List<TeamMessage> leadMsgs = messageBus.readInbox("lead");
        assertThat(leadMsgs).hasSize(1);
        assertThat(leadMsgs.get(0).getContent()).isEqualTo("Reply");
    }

    // ── 2. readInbox drains the file ──────────────────────────────────

    @Test
    void shouldDrainFileAfterReading() {
        messageBus.send("lead", "worker", "Message 1", TeamMessage.Type.message);

        List<TeamMessage> first = messageBus.readInbox("worker");
        assertThat(first).hasSize(1);

        List<TeamMessage> second = messageBus.readInbox("worker");
        assertThat(second).isEmpty(); // file should be drained
    }

    // ── 3. broadcast ──────────────────────────────────────────────────

    @Test
    void shouldBroadcastToMultipleTeammates() {
        List<String> names = List.of("worker1", "worker2", "worker3");
        messageBus.broadcast("lead", "Broadcast message", names);

        for (String name : names) {
            List<TeamMessage> msgs = messageBus.readInbox(name);
            assertThat(msgs).hasSize(1);
            assertThat(msgs.get(0).getType()).isEqualTo(TeamMessage.Type.broadcast);
            assertThat(msgs.get(0).getContent()).isEqualTo("Broadcast message");
            // Same requestId for all broadcast messages
        }
    }

    // ── 4. empty inbox ────────────────────────────────────────────────

    @Test
    void shouldReturnEmptyListForNonExistentInbox() {
        List<TeamMessage> msgs = messageBus.readInbox("nonexistent");
        assertThat(msgs).isEmpty();
    }

    // ── 5. thread safety ──────────────────────────────────────────────

    @Test
    void shouldBeThreadSafeForConcurrentSends() throws Exception {
        int threadCount = 10;
        int messagesPerThread = 50;
        CountDownLatch latch = new CountDownLatch(threadCount);
        var executor = Executors.newFixedThreadPool(threadCount);

        for (int t = 0; t < threadCount; t++) {
            final int threadId = t;
            executor.submit(() -> {
                try {
                    for (int i = 0; i < messagesPerThread; i++) {
                        messageBus.send("sender" + threadId, "worker",
                                "Msg " + threadId + "-" + i, TeamMessage.Type.message);
                    }
                } finally {
                    latch.countDown();
                }
            });
        }

        latch.await();
        executor.shutdown();

        List<TeamMessage> msgs = messageBus.readInbox("worker");
        assertThat(msgs).hasSize(threadCount * messagesPerThread);
    }

    // ── 6. special character escaping ─────────────────────────────────

    @Test
    void shouldPreserveSpecialCharactersInContent() {
        String content = "Line 1\nLine 2\twith tab\r\nand \"quotes\" and \\backslashes\\";
        messageBus.send("lead", "worker", content, TeamMessage.Type.message);

        List<TeamMessage> msgs = messageBus.readInbox("worker");
        assertThat(msgs).hasSize(1);
        assertThat(msgs.get(0).getContent()).isEqualTo(content);
    }

    // ── 7. message type preservation ──────────────────────────────────

    @Test
    void shouldPreserveAllMessageTypes() {
        messageBus.send("lead", "worker", "Regular", TeamMessage.Type.message);
        messageBus.send("lead", "worker", "Broadcast", TeamMessage.Type.broadcast);
        messageBus.send("lead", "worker", "Shutdown?", TeamMessage.Type.shutdown_request);
        messageBus.send("worker", "lead", "OK", TeamMessage.Type.shutdown_response);
        messageBus.send("worker", "lead", "Plan?", TeamMessage.Type.plan_approval_request);
        messageBus.send("lead", "worker", "Approved", TeamMessage.Type.plan_approval_response);

        List<TeamMessage> workerMsgs = messageBus.readInbox("worker");
        assertThat(workerMsgs).hasSize(4);
        assertThat(workerMsgs).extracting(TeamMessage::getType).containsExactly(
                TeamMessage.Type.message,
                TeamMessage.Type.broadcast,
                TeamMessage.Type.shutdown_request,
                TeamMessage.Type.plan_approval_response
        );

        List<TeamMessage> leadMsgs = messageBus.readInbox("lead");
        assertThat(leadMsgs).hasSize(2);
        assertThat(leadMsgs).extracting(TeamMessage::getType).containsExactly(
                TeamMessage.Type.shutdown_response,
                TeamMessage.Type.plan_approval_request
        );
    }
}
