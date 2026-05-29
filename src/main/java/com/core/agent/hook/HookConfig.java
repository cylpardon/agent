package com.core.agent.hook;

import java.util.List;

/**
 * A configured hook — matches a tool event and runs a shell command.
 * Serialized from hooks.json.
 */
public class HookConfig {
    private HookEvent event;
    private HookMatcher matcher;
    private String command;
    private boolean async; // fire-and-forget, don't wait for result

    public HookConfig() {}

    public HookConfig(HookEvent event, String matcherPattern, String command, boolean async) {
        this.event = event;
        this.matcher = new HookMatcher(matcherPattern);
        this.command = command;
        this.async = async;
    }

    public HookEvent getEvent() { return event; }
    public void setEvent(HookEvent event) { this.event = event; }

    public HookMatcher getMatcher() { return matcher; }
    public void setMatcher(HookMatcher matcher) { this.matcher = matcher; }

    // JSON alias
    public void setMatcher(String pattern) { this.matcher = new HookMatcher(pattern); }

    public String getCommand() { return command; }
    public void setCommand(String command) { this.command = command; }

    public boolean isAsync() { return async; }
    public void setAsync(boolean async) { this.async = async; }

    @Override
    public String toString() {
        return event + " [" + matcher + "] → " + command;
    }
}
