package com.core.agent.team;

import java.time.Instant;

/**
 * A structured protocol message between team agents (S10 upgrade).
 * Adds request IDs for matching requests to responses.
 */
public class TeamMessage {
    public enum Type {
        message, broadcast,
        shutdown_request, shutdown_response,
        plan_approval_request, plan_approval_response
    }

    private final String requestId; // UUID for matching request ↔ response
    private final String from;
    private final String to;
    private final Type type;
    private final String content;
    private final String payload;
    private final long timestamp;

    public TeamMessage(String from, String to, Type type, String content) {
        this(java.util.UUID.randomUUID().toString().substring(0, 8), from, to, type, content, "");
    }

    public TeamMessage(String requestId, String from, String to, Type type, String content) {
        this(requestId, from, to, type, content, "");
    }

    public TeamMessage(String requestId, String from, String to, Type type, String content, String payload) {
        this.requestId = requestId;
        this.from = from;
        this.to = to;
        this.type = type;
        this.content = content;
        this.payload = payload != null ? payload : "";
        this.timestamp = Instant.now().toEpochMilli();
    }

    public String getRequestId() { return requestId; }
    public String getFrom() { return from; }
    public String getTo() { return to; }
    public Type getType() { return type; }
    public String getContent() { return content; }
    public String getPayload() { return payload; }
    public long getTimestamp() { return timestamp; }

    /** Create a response message matching this request. */
    public TeamMessage respond(Type responseType, String responseContent) {
        return new TeamMessage(requestId, to, from, responseType, responseContent, payload);
    }

    @Override
    public String toString() {
        return "[" + type + " #" + requestId + "] " + from + " → " + to + ": " +
                (content.length() > 100 ? content.substring(0, 100) + "..." : content);
    }
}
