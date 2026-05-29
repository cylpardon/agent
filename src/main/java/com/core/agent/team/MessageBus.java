package com.core.agent.team;

import com.core.agent.config.AgentConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;

/**
 * File-based JSONL mailbox — messages persist to disk as a write-ahead log.
 * Each teammate has a .team/inbox/{name}.jsonl file.
 * The in-memory Mailbox is the primary read path; files are used for crash recovery.
 *
 * Thread safety: synchronized on file path intern() so different teammates'
 * files can be written in parallel while the same file is serialized.
 */
public class MessageBus {

    private static final Logger log = LoggerFactory.getLogger(MessageBus.class);

    private final Path inboxDir;

    public MessageBus(AgentConfig config) {
        this.inboxDir = Path.of(config.getWorkspace(), ".team", "inbox");
        try {
            Files.createDirectories(inboxDir);
        } catch (IOException e) {
            log.error("Failed to create team inbox directory: {}", e.getMessage());
        }
    }

    // ── Send ─────────────────────────────────────────────────────────

    /**
     * Append a message as one JSON line to the recipient's inbox file.
     */
    public void send(String sender, String to, String content, TeamMessage.Type type) {
        String requestId = java.util.UUID.randomUUID().toString().substring(0, 8);
        TeamMessage msg = new TeamMessage(requestId, sender, to, type, content);
        send(msg);
    }

    /**
     * Append a pre-built TeamMessage to the recipient's inbox file.
     */
    public void send(TeamMessage msg) {
        Path file = inboxDir.resolve(msg.getTo() + ".jsonl");
        String json = serializeMessage(msg);
        synchronized (file.toString().intern()) {
            try {
                Files.writeString(file, json + "\n", StandardOpenOption.CREATE, StandardOpenOption.APPEND);
            } catch (IOException e) {
                log.error("Failed to write message to {}: {}", file, e.getMessage());
            }
        }
    }

    // ── Read / Drain ──────────────────────────────────────────────────

    /**
     * Read all messages from {name}.jsonl and drain (delete) the file.
     * Returns empty list if the file doesn't exist or is empty.
     */
    public List<TeamMessage> readInbox(String name) {
        Path file = inboxDir.resolve(name + ".jsonl");
        List<TeamMessage> messages = new ArrayList<>();
        synchronized (file.toString().intern()) {
            try {
                if (!Files.exists(file)) {
                    return messages;
                }
                List<String> lines = Files.readAllLines(file);
                for (String line : lines) {
                    if (line.isBlank()) continue;
                    TeamMessage msg = parseMessage(line);
                    if (msg != null) {
                        messages.add(msg);
                    }
                }
                // Drain: delete file after reading
                Files.delete(file);
            } catch (IOException e) {
                log.error("Failed to read inbox for {}: {}", name, e.getMessage());
            }
        }
        return messages;
    }

    // ── Broadcast ─────────────────────────────────────────────────────

    /**
     * Send the same broadcast message to multiple teammate inbox files.
     */
    public void broadcast(String sender, String content, List<String> teammateNames) {
        String requestId = java.util.UUID.randomUUID().toString().substring(0, 8);
        for (String name : teammateNames) {
            TeamMessage msg = new TeamMessage(requestId, sender, name, TeamMessage.Type.broadcast, content);
            send(msg);
        }
    }

    // ── Manual JSON serialization (matching TaskFileManager pattern) ──

    private String serializeMessage(TeamMessage msg) {
        StringBuilder sb = new StringBuilder();
        sb.append("{\"requestId\":\"").append(esc(msg.getRequestId())).append("\"");
        sb.append(",\"from\":\"").append(esc(msg.getFrom())).append("\"");
        sb.append(",\"to\":\"").append(esc(msg.getTo())).append("\"");
        sb.append(",\"type\":\"").append(esc(msg.getType().name())).append("\"");
        sb.append(",\"content\":\"").append(esc(msg.getContent() != null ? msg.getContent() : "")).append("\"");
        sb.append(",\"payload\":\"").append(esc(msg.getPayload() != null ? msg.getPayload() : "")).append("\"");
        sb.append(",\"timestamp\":").append(msg.getTimestamp());
        sb.append("}");
        return sb.toString();
    }

    private TeamMessage parseMessage(String json) {
        try {
            String requestId = extractString(json, "requestId");
            String from = extractString(json, "from");
            String to = extractString(json, "to");
            String typeStr = extractString(json, "type");
            String content = extractString(json, "content");
            String payload = extractString(json, "payload");
            long timestamp = extractLong(json, "timestamp");

            TeamMessage.Type type;
            try {
                type = TeamMessage.Type.valueOf(typeStr);
            } catch (IllegalArgumentException e) {
                type = TeamMessage.Type.message;
            }

            return new TeamMessage(requestId, from, to, type, content, payload);
        } catch (Exception e) {
            log.warn("Failed to parse message JSON: {}", e.getMessage());
            return null;
        }
    }

    // ── JSON helpers ──────────────────────────────────────────────────

    private String esc(String s) {
        if (s == null) return "";
        return s.replace("\\", "\\\\")
                .replace("\"", "\\\"")
                .replace("\n", "\\n")
                .replace("\r", "\\r")
                .replace("\t", "\\t");
    }

    private String unesc(String s) {
        if (s == null) return "";
        StringBuilder sb = new StringBuilder();
        int i = 0;
        while (i < s.length()) {
            char c = s.charAt(i);
            if (c == '\\' && i + 1 < s.length()) {
                char next = s.charAt(i + 1);
                switch (next) {
                    case 'n' -> sb.append('\n');
                    case 'r' -> sb.append('\r');
                    case 't' -> sb.append('\t');
                    case '\\' -> sb.append('\\');
                    case '"' -> sb.append('"');
                    default -> { sb.append(c); sb.append(next); }
                }
                i += 2;
            } else {
                sb.append(c);
                i++;
            }
        }
        return sb.toString();
    }

    private String extractString(String json, String key) {
        int idx = json.indexOf("\"" + key + "\":");
        if (idx < 0) return "";
        // Find opening quote after the colon
        int start = json.indexOf("\"", idx + key.length() + 3);
        if (start < 0) return "";
        // Walk to find unescaped closing quote
        int end = start + 1;
        while (end < json.length()) {
            char c = json.charAt(end);
            if (c == '\\') {
                end += 2; // skip escaped character (e.g. \", \\, \n, \t, \r)
            } else if (c == '"') {
                break; // found unescaped closing quote
            } else {
                end++;
            }
        }
        if (end >= json.length()) return "";
        return unesc(json.substring(start + 1, end));
    }

    private long extractLong(String json, String key) {
        int idx = json.indexOf("\"" + key + "\":");
        if (idx < 0) return 0;
        int start = idx + key.length() + 3;
        while (start < json.length() && (json.charAt(start) == ' ' || json.charAt(start) == '\n')) start++;
        int end = start;
        while (end < json.length() && (Character.isDigit(json.charAt(end)) || json.charAt(end) == '-')) end++;
        if (end == start) return 0;
        return Long.parseLong(json.substring(start, end));
    }
}
