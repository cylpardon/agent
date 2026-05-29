package com.core.agent.model;

import java.util.List;

public class AgentResponse {
    private String finalText;
    private List<Message> messages;

    public AgentResponse() {
    }

    public AgentResponse(String finalText, List<Message> messages) {
        this.finalText = finalText;
        this.messages = messages;
    }

    public String getFinalText() {
        return finalText;
    }

    public void setFinalText(String finalText) {
        this.finalText = finalText;
    }

    public List<Message> getMessages() {
        return messages;
    }

    public void setMessages(List<Message> messages) {
        this.messages = messages;
    }
}
