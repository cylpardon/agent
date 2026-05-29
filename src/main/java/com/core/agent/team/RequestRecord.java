package com.core.agent.team;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;

/**
 * A typed protocol request record with state machine and file persistence.
 * Replaces the untyped Map&lt;String,Map&lt;String,Object&gt;&gt; that was previously
 * used to track pending shutdown and plan_approval requests.
 */
public class RequestRecord {

    public enum Kind { shutdown, plan }
    public enum Status { pending, approved, rejected }

    private final String requestId;
    private final Kind kind;
    private Status status;
    private final String from;
    private final String to;
    private final String payload;
    private long timestamp;

    public RequestRecord(String requestId, Kind kind, String from, String to, String payload) {
        this.requestId = requestId;
        this.kind = kind;
        this.status = Status.pending;
        this.from = from;
        this.to = to;
        this.payload = payload != null ? payload : "";
        this.timestamp = Instant.now().toEpochMilli();
    }

    public String getRequestId() { return requestId; }
    public Kind getKind() { return kind; }
    public Status getStatus() { return status; }
    public String getFrom() { return from; }
    public String getTo() { return to; }
    public String getPayload() { return payload; }
    public long getTimestamp() { return timestamp; }

    /**
     * State machine: can only transition from pending once.
     * Repeated calls throw IllegalStateException.
     */
    public void setStatus(Status newStatus) {
        if (this.status != Status.pending) {
            throw new IllegalStateException(
                    "Request #" + requestId + " already " + this.status + ", cannot change to " + newStatus);
        }
        if (newStatus == Status.pending) {
            return;
        }
        this.status = newStatus;
    }

    /**
     * Produce the correct response TeamMessage for this request.
     * Shutdown: response from lead→target (from/to unchanged).
     * Plan: response from lead→submitter (from/to swapped).
     */
    public TeamMessage respondMessage(boolean approved) {
        String content;
        TeamMessage.Type responseType;
        String responseFrom, responseTo;

        if (kind == Kind.shutdown) {
            responseType = TeamMessage.Type.shutdown_response;
            responseFrom = from;
            responseTo = to;
            content = approved ? "Shutdown approved. You may shut down." : "Shutdown denied. Continue working.";
        } else {
            responseType = TeamMessage.Type.plan_approval_response;
            responseFrom = to;
            responseTo = from;
            content = approved ? "Plan approved. Proceed." : "Plan rejected. Revise and resubmit.";
        }

        return new TeamMessage(requestId, responseFrom, responseTo, responseType, content);
    }

    // ── Persistence ──────────────────────────────────────────────────

    public static void save(RequestRecord record, Path path) throws IOException {
        Path dir = path.getParent();
        if (dir != null) {
            Files.createDirectories(dir);
        }
        Path tmp = path.resolveSibling(path.getFileName().toString() + ".tmp");
        StringBuilder sb = new StringBuilder();
        sb.append("{\"requestId\":\"").append(esc(record.requestId)).append("\"");
        sb.append(",\"kind\":\"").append(esc(record.kind.name())).append("\"");
        sb.append(",\"status\":\"").append(esc(record.status.name())).append("\"");
        sb.append(",\"from\":\"").append(esc(record.from)).append("\"");
        sb.append(",\"to\":\"").append(esc(record.to)).append("\"");
        sb.append(",\"payload\":\"").append(esc(record.payload)).append("\"");
        sb.append(",\"timestamp\":").append(record.timestamp);
        sb.append("}");
        Files.writeString(tmp, sb.toString());
        Files.move(tmp, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
    }

    public static RequestRecord load(Path path) throws IOException {
        String json = Files.readString(path);
        String requestId = extractString(json, "requestId");
        String kindStr = extractString(json, "kind");
        String statusStr = extractString(json, "status");
        String from = extractString(json, "from");
        String to = extractString(json, "to");
        String payload = extractString(json, "payload");
        long timestamp = extractLong(json, "timestamp");

        Kind kind = Kind.valueOf(kindStr);
        Status status = statusStr.isEmpty() ? Status.pending : Status.valueOf(statusStr);

        RequestRecord record = new RequestRecord(requestId, kind, from, to, payload);
        record.status = status;
        if (timestamp > 0) {
            record.timestamp = timestamp;
        }
        return record;
    }

    // ── JSON helpers (same pattern as MessageBus) ─────────────────────

    private static String esc(String s) {
        if (s == null) return "";
        return s.replace("\\", "\\\\")
                .replace("\"", "\\\"")
                .replace("\n", "\\n")
                .replace("\r", "\\r")
                .replace("\t", "\\t");
    }

    private static String unesc(String s) {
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

    static String extractString(String json, String key) {
        int idx = json.indexOf("\"" + key + "\":");
        if (idx < 0) return "";
        int start = json.indexOf("\"", idx + key.length() + 3);
        if (start < 0) return "";
        int end = start + 1;
        while (end < json.length()) {
            char c = json.charAt(end);
            if (c == '\\') {
                end += 2;
            } else if (c == '"') {
                break;
            } else {
                end++;
            }
        }
        if (end >= json.length()) return "";
        return unesc(json.substring(start + 1, end));
    }

    static long extractLong(String json, String key) {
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
