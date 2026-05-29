package com.core.agent.memory;

/**
 * A single memory entry — persisted across sessions.
 */
public class MemoryItem {
    private String topic;
    private String content;
    private long timestamp;

    public MemoryItem() {}

    public MemoryItem(String topic, String content) {
        this.topic = topic;
        this.content = content;
        this.timestamp = System.currentTimeMillis();
    }

    public String getTopic() { return topic; }
    public void setTopic(String topic) { this.topic = topic; }

    public String getContent() { return content; }
    public void setContent(String content) { this.content = content; }

    public long getTimestamp() { return timestamp; }
    public void setTimestamp(long timestamp) { this.timestamp = timestamp; }
}
