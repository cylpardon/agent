package com.core.agent.team;

import com.core.agent.config.AgentConfig;
import com.core.agent.model.LLMResponse;
import com.core.agent.model.Message;
import com.core.agent.model.ToolDefinition;
import com.core.agent.service.LLMClient;
import com.core.agent.service.ToolRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Manages a team of named agents with structured protocol communication (S10 upgrade).
 * Adds Shutdown Handshake and Plan Approval Protocol on top of S09 messaging.
 */
@Component
public class TeamManager {

    private static final Logger log = LoggerFactory.getLogger(TeamManager.class);
    private static final int MAX_INBOX_POLL_MS = 2000;
    private static final int MAX_TEAMMATE_ROUNDS = 20;

    private final Map<String, Teammate> teammates = new ConcurrentHashMap<>();
    private final LLMClient llmClient;
    private final MessageBus messageBus;
    private final AgentConfig agentConfig;
    private volatile ToolRegistry toolRegistry;

    // ── S16: Typed protocol request records with file persistence ─────
    private final Map<String, RequestRecord> pendingRequests = new ConcurrentHashMap<>();
    private final Path requestsDir;

    public TeamManager(LLMClient llmClient, AgentConfig agentConfig) {
        this.llmClient = llmClient;
        this.agentConfig = agentConfig;
        this.messageBus = new MessageBus(agentConfig);
        this.requestsDir = Path.of(agentConfig.getWorkspace(), ".team", "requests");
        // Auto-register lead agent so it can send/receive messages
        Teammate lead = new Teammate("lead", "Team Lead / Coordinator", new Mailbox());
        this.teammates.put("lead", lead);
        // Recover previously persisted teammates from disk
        recoverFromDisk();
        // Recover pending request records from disk
        recoverRequests();
    }

    /** Set after construction to break circular dependency with ToolRegistry. */
    public void setToolRegistry(ToolRegistry toolRegistry) {
        this.toolRegistry = toolRegistry;
    }

    /**
     * Recover teammates and their messages from .team/config.json and inbox files.
     * Restores Mailbox entries but does NOT restart teammate threads
     * (LLM config/task context may have changed since last run).
     */
    private void recoverFromDisk() {
        Path configPath = Path.of(agentConfig.getWorkspace(), ".team", "config.json");
        if (!Files.exists(configPath)) {
            return;
        }

        TeamConfig config = TeamConfig.load(configPath);
        for (TeamConfig.Member member : config.getTeammates()) {
            if (member.getStatus() == TeamConfig.Member.Status.shutdown) {
                continue; // Don't recover explicitly shut-down teammates
            }

            Teammate tm = teammates.get(member.getName());
            if (tm == null) {
                // New teammate from disk — create mailbox and register
                Mailbox mailbox = new Mailbox();
                tm = new Teammate(member.getName(), member.getRole(), mailbox);
                teammates.put(member.getName(), tm);
                log.info("Recovered teammate '{}' from disk", member.getName());
            }

            // Replay persisted messages into in-memory mailbox
            List<TeamMessage> msgs = messageBus.readInbox(member.getName());
            for (TeamMessage msg : msgs) {
                tm.getMailbox().deliver(msg);
            }
            if (!msgs.isEmpty()) {
                log.info("Replayed {} messages for '{}'", msgs.size(), member.getName());
            }
        }
    }

    /**
     * Recover pending request records from .team/requests/*.json.
     * Only records with status=pending are restored to the in-memory map.
     */
    private void recoverRequests() {
        try {
            if (!Files.exists(requestsDir)) {
                return;
            }
            try (var stream = Files.list(requestsDir)) {
                stream.filter(p -> p.toString().endsWith(".json")).forEach(p -> {
                    try {
                        RequestRecord record = RequestRecord.load(p);
                        if (record.getStatus() == RequestRecord.Status.pending) {
                            pendingRequests.put(record.getRequestId(), record);
                            log.info("Recovered pending {} request #{} from disk", record.getKind(), record.getRequestId());
                        }
                    } catch (Exception e) {
                        log.warn("Failed to load request record {}: {}", p.getFileName(), e.getMessage());
                    }
                });
            }
        } catch (IOException e) {
            log.warn("Failed to recover request records: {}", e.getMessage());
        }
    }

    // ── Spawn / Shutdown ──────────────────────────────────────────────

    public String spawn(String name, String role, String initialTask) {
        if (teammates.containsKey(name)) {
            return "Error: Teammate '" + name + "' already exists. Use a unique name.";
        }

        Mailbox mailbox = new Mailbox();
        Teammate tm = new Teammate(name, role, mailbox);
        teammates.put(name, tm);

        persistConfig();

        Thread thread = new Thread(() -> runAgentLoop(tm, initialTask));
        thread.setDaemon(true);
        thread.setName("team-" + name);
        tm.setThread(thread);
        thread.start();

        log.info("Teammate '{}' spawned: {}", name, role);
        return "Teammate '" + name + "' started: " + role;
    }

    /**
     * S10: Graceful shutdown via handshake.
     * Lead sends shutdown_request → teammate processes → teammate sends shutdown_response.
     */
    public String requestShutdown(String name) {
        Teammate tm = teammates.get(name);
        if (tm == null) return "Teammate not found: " + name;

        TeamMessage req = new TeamMessage("lead", name,
                TeamMessage.Type.shutdown_request, "Shutdown requested. Please respond with shutdown_response.");
        tm.getMailbox().deliver(req);
        messageBus.send(req); // dual-write to file WAL

        // Track pending shutdown with typed record
        RequestRecord record = new RequestRecord(req.getRequestId(), RequestRecord.Kind.shutdown,
                "lead", name, "");
        pendingRequests.put(record.getRequestId(), record);
        try {
            RequestRecord.save(record, requestsDir.resolve(record.getRequestId() + ".json"));
        } catch (IOException e) {
            log.error("Failed to persist request record: {}", e.getMessage());
        }

        log.info("Shutdown requested for '{}' (request #{}), awaiting response", name, req.getRequestId());
        return "Shutdown requested for '" + name + "' (request #" + req.getRequestId() + "). Awaiting teammate response.";
    }

    /**
     * S10: Handle a plan approval request from a teammate.
     */
    public String requestPlanApproval(String from, String plan) {
        Teammate lead = teammates.get("lead");
        if (lead == null) return "Lead not found";

        TeamMessage req = new TeamMessage(from, "lead",
                TeamMessage.Type.plan_approval_request, plan);
        lead.getMailbox().deliver(req);
        messageBus.send(req); // dual-write to file WAL

        // Track pending plan approval with typed record, storing plan in payload
        RequestRecord record = new RequestRecord(req.getRequestId(), RequestRecord.Kind.plan,
                from, "lead", plan);
        pendingRequests.put(record.getRequestId(), record);
        try {
            RequestRecord.save(record, requestsDir.resolve(record.getRequestId() + ".json"));
        } catch (IOException e) {
            log.error("Failed to persist request record: {}", e.getMessage());
        }

        log.info("Plan approval requested by '{}' (#{}): {}", from, req.getRequestId(),
                plan.length() > 60 ? plan.substring(0, 60) + "..." : plan);
        return "Plan submitted for approval (request #" + req.getRequestId() + "). Awaiting lead review.";
    }

    /**
     * S10: Lead approves or rejects a pending request.
     */
    public String approve(String requestId, boolean approved) {
        // Try in-memory first, fall back to disk (cross-session recovery)
        RequestRecord record = pendingRequests.remove(requestId);

        if (record == null) {
            Path recordPath = requestsDir.resolve(requestId + ".json");
            if (!Files.exists(recordPath)) {
                return "Request not found: " + requestId;
            }
            try {
                record = RequestRecord.load(recordPath);
            } catch (IOException e) {
                return "Failed to load request: " + requestId;
            }
        }

        // State machine transition
        try {
            record.setStatus(approved ? RequestRecord.Status.approved : RequestRecord.Status.rejected);
        } catch (IllegalStateException e) {
            return "Request already processed: " + requestId;
        }

        // Persist updated status
        try {
            RequestRecord.save(record, requestsDir.resolve(requestId + ".json"));
        } catch (IOException e) {
            log.error("Failed to save request record: {}", e.getMessage());
        }

        // Send response message via respondMessage()
        TeamMessage response = record.respondMessage(approved);
        Teammate target = teammates.get(response.getTo());
        if (target != null) {
            target.getMailbox().deliver(response);
            messageBus.send(response); // dual-write to file WAL
        }

        // For shutdown: execute shutdown
        if (record.getKind() == RequestRecord.Kind.shutdown && approved) {
            String teammateName = record.getTo();
            Teammate tm = teammates.get(teammateName);
            if (tm != null) {
                tm.shutdown();
                teammates.remove(teammateName);
                persistConfig(); // persist shutdown status
                log.info("Teammate '{}' shutdown approved and executed", teammateName);
            }
        }

        String action = approved ? "Approved " : "Rejected ";
        return action + record.getKind() + " request #" + requestId + ".";
    }

    /** Get pending requests for lead review. */
    public String pendingRequests() {
        if (pendingRequests.isEmpty()) {
            return "(no pending requests)";
        }
        StringBuilder sb = new StringBuilder("Pending requests:\n");
        for (RequestRecord r : pendingRequests.values()) {
            sb.append("  #").append(r.getRequestId()).append(": ")
                    .append(r.getKind()).append(" from ").append(r.getFrom())
                    .append(" → ").append(r.getTo()).append("\n");
        }
        return sb.toString().trim();
    }

    // Legacy shutdown (kept for direct calls)
    public String shutdown(String name) {
        return requestShutdown(name);
    }

    // ── Messaging ─────────────────────────────────────────────────────

    public String send(String from, String to, String content) {
        Teammate tm = teammates.get(to);
        if (tm == null) return "Teammate not found: " + to;

        TeamMessage msg = new TeamMessage(from, to, TeamMessage.Type.message, content);
        tm.getMailbox().deliver(msg);
        messageBus.send(msg); // dual-write to file WAL
        log.info("Message sent: {} → {}", from, to);
        return "Message sent to " + to;
    }

    public String broadcast(String from, String content) {
        int count = 0;
        for (Teammate tm : teammates.values()) {
            if (tm.getName().equals(from)) continue;
            TeamMessage msg = new TeamMessage(from, tm.getName(), TeamMessage.Type.broadcast, content);
            tm.getMailbox().deliver(msg);
            messageBus.send(msg); // dual-write to file WAL
            count++;
        }
        log.info("Broadcast from {} to {} teammates", from, count);
        return "Broadcast to " + count + " teammates";
    }

    public String checkInbox(String name) {
        Teammate tm = teammates.get(name);
        if (tm == null) return "Teammate not found: " + name;

        List<TeamMessage> msgs = tm.getMailbox().drainAll();
        if (msgs.isEmpty()) return "(inbox empty)";

        StringBuilder sb = new StringBuilder("Inbox for " + name + " (" + msgs.size() + " messages):\n");
        for (TeamMessage m : msgs) {
            sb.append(m.toString()).append("\n");
        }
        return sb.toString().trim();
    }

    public String status() {
        if (teammates.size() <= 1) return "No teammates spawned yet. Use team_spawn to create one.";

        StringBuilder sb = new StringBuilder("Team status:\n  lead [Team Lead] (you)\n");
        for (Teammate tm : teammates.values()) {
            if ("lead".equals(tm.getName())) continue;
            sb.append(String.format("  %s [%s] inbox=%d running=%s\n",
                    tm.getName(), tm.getRole(),
                    tm.getMailbox().size(), tm.isRunning()));
        }
        return sb.toString().trim();
    }

    public Teammate getTeammate(String name) {
        return teammates.get(name);
    }

    // ── Agent Loop (runs in teammate's thread) ─────────────────────────

    private void runAgentLoop(Teammate tm, String initialTask) {
        try {
            List<ToolDefinition> tools = toolRegistry.getToolDefinitionsExcluding(
                    "task", "task_create", "task_update", "task_list", "task_get");
            // Teammates can use team_send/team_inbox/team_broadcast but NOT team_spawn (no recursion)
            // and NOT background tools (they're for the lead)
            List<ToolDefinition> teammateTools = new ArrayList<>();
            for (ToolDefinition t : tools) {
                String name = t.getName();
                if (name.equals("team_spawn") || name.equals("team_status")
                        || name.startsWith("background_")) {
                    continue;
                }
                teammateTools.add(t);
            }

            List<Message> messages = new ArrayList<>();
            String setup = "You are a team agent named '" + tm.getName() + "'. Role: " + tm.getRole() + ". " +
                    "You can use tools to complete tasks. Use team_inbox to check for messages from teammates. " +
                    "Use team_send to reply. When done with a task, check inbox for new work.";
            messages.add(new Message("user", setup + "\n\nTask: " + initialTask));

            int round = 0;
            while (tm.isRunning() && round < MAX_TEAMMATE_ROUNDS) {
                round++;

                // Check for messages from teammates
                List<TeamMessage> inbox = tm.getMailbox().drainAll();
                if (!inbox.isEmpty()) {
                    StringBuilder inboxText = new StringBuilder("<team-inbox>\n");
                    for (TeamMessage m : inbox) {
                        // S10: Protocol message handling
                        if (m.getType() == TeamMessage.Type.shutdown_request) {
                            inboxText.append("[PROTOCOL] Shutdown request #").append(m.getRequestId())
                                    .append(" from ").append(m.getFrom()).append(". ")
                                    .append("Use team_send to reply with shutdown_response.\n");
                        } else if (m.getType() == TeamMessage.Type.shutdown_response) {
                            inboxText.append("[PROTOCOL] Shutdown response #").append(m.getRequestId())
                                    .append(" from ").append(m.getFrom()).append(": ")
                                    .append(m.getContent()).append("\n");
                            tm.shutdown();
                        } else if (m.getType() == TeamMessage.Type.plan_approval_request) {
                            inboxText.append("[PROTOCOL] Plan approval requested #").append(m.getRequestId())
                                    .append(" by ").append(m.getFrom()).append(":\n")
                                    .append(m.getContent()).append("\n")
                                    .append("Use team_approve(request_id=\"").append(m.getRequestId())
                                    .append("\", approved=true/false) to respond.\n");
                        } else if (m.getType() == TeamMessage.Type.plan_approval_response) {
                            inboxText.append("[PROTOCOL] Plan review #").append(m.getRequestId())
                                    .append(" from ").append(m.getFrom()).append(": ")
                                    .append(m.getContent()).append("\n");
                        } else {
                            inboxText.append("From ").append(m.getFrom()).append(": ")
                                    .append(m.getContent()).append("\n");
                        }
                    }
                    inboxText.append("</team-inbox>\nRespond to these messages if needed.");
                    messages.add(new Message("user", inboxText.toString()));
                }

                if (!tm.isRunning()) break;

                LLMResponse response = llmClient.chat(messages, teammateTools);
                String stopReason = response.getStopReason();

                if (response.getContent() == null) break;

                List<Map<String, Object>> assistantContent = new ArrayList<>();
                List<Map<String, Object>> toolResults = new ArrayList<>();

                for (var block : response.getContent()) {
                    assistantContent.add(block.toMap());

                    if ("tool_use".equals(block.getType())) {
                        String toolName = block.getName();
                        // Route team tools to TeamManager, others to ToolRegistry
                        String result = executeTeamTool(tm, toolName, block.getInput());
                        if (result == null) {
                            result = toolRegistry.execute(toolName,
                                    block.getInput() != null ? block.getInput() : Map.of());
                        }

                        Map<String, Object> tr = new LinkedHashMap<>();
                        tr.put("type", "tool_result");
                        tr.put("tool_use_id", block.getId());
                        tr.put("content", result);
                        toolResults.add(tr);
                    }
                }

                messages.add(new Message("assistant", assistantContent));
                if (!toolResults.isEmpty()) {
                    messages.add(new Message("user", toolResults));
                }

                if (!"tool_use".equals(stopReason) && toolResults.isEmpty()) {
                    break; // no more work
                }

                // If idle and no pending messages, wait briefly
                if (tm.getMailbox().isEmpty() && toolResults.isEmpty()) {
                    TeamMessage msg = tm.getMailbox().poll(MAX_INBOX_POLL_MS);
                    if (msg != null) {
                        // Put it back for next iteration
                        tm.getMailbox().deliver(msg);
                    }
                }
            }

            log.info("Teammate '{}' finished after {} rounds", tm.getName(), round);
        } catch (Exception e) {
            log.error("Teammate '{}' error: {}", tm.getName(), e.getMessage());
        } finally {
            tm.shutdown();
            persistConfig(); // persist status change
        }
    }

    private String executeTeamTool(Teammate tm, String toolName, Map<String, Object> input) {
        return switch (toolName) {
            case "team_inbox" -> checkInbox(tm.getName());
            case "team_send" -> send(tm.getName(), (String) input.get("to"), (String) input.get("content"));
            case "team_broadcast" -> broadcast(tm.getName(), (String) input.get("content"));
            case "team_approve" -> approve((String) input.get("request_id"),
                    !("false".equals(String.valueOf(input.get("approved")))));
            case "team_pending" -> pendingRequests();
            default -> null; // not a team tool, let ToolRegistry handle
        };
    }

    // ── Persistence ───────────────────────────────────────────────────

    /**
     * Serialize current teammate list to .team/config.json.
     * Called after every structural change (spawn, shutdown, loop exit).
     */
    private void persistConfig() {
        TeamConfig config = new TeamConfig();
        for (Teammate tm : teammates.values()) {
            TeamConfig.Member.Status status;
            if (!tm.isRunning()) {
                status = TeamConfig.Member.Status.shutdown;
            } else {
                status = TeamConfig.Member.Status.idle;
            }
            config.addTeammate(new TeamConfig.Member(tm.getName(), tm.getRole(), status));
        }
        Path configPath = Path.of(agentConfig.getWorkspace(), ".team", "config.json");
        TeamConfig.save(config, configPath);
    }

    // ── Inner class ───────────────────────────────────────────────────

    public static class Teammate {
        private final String name;
        private final String role;
        private final Mailbox mailbox;
        private Thread thread;
        private final AtomicBoolean running = new AtomicBoolean(true);

        Teammate(String name, String role, Mailbox mailbox) {
            this.name = name;
            this.role = role;
            this.mailbox = mailbox;
        }

        public String getName() { return name; }
        public String getRole() { return role; }
        public Mailbox getMailbox() { return mailbox; }
        public boolean isRunning() { return running.get(); }
        public void shutdown() { running.set(false); }
        public void setThread(Thread t) { this.thread = t; }
        public Thread getThread() { return thread; }
    }
}
