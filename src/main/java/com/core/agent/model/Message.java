package com.core.agent.model;

public class Message {
    private String role;
    private Object content;

    public Message() {
    }

    public Message(String role, Object content) {
        this.role = role;
        this.content = content;
    }

    public String getRole() {
        return role;
    }

    public void setRole(String role) {
        this.role = role;
    }

    public Object getContent() {
        return content;
    }

    public void setContent(Object content) {
        this.content = content;
    }
}
