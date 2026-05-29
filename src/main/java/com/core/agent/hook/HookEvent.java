package com.core.agent.hook;

/**
 * Lifecycle events where hooks can fire.
 */
public enum HookEvent {
    /** Before a tool executes. Can block execution (exit code 2). */
    PreToolUse,
    /** After a tool completes successfully (result does not start with "Error:"). */
    PostToolUse,
    /** After a tool fails (result starts with "Error:"). */
    PostToolUseFailure,
    /** When user submits a prompt, before agent processing. */
    UserPromptSubmit,
    /** After the main agent loop finishes. */
    Stop,
    /** When a sub-agent is spawned. */
    SubagentStart,
    /** When a sub-agent completes. */
    SubagentStop
}
