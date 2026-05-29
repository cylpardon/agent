package com.core.agent.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * S11: Error recovery state machine with escalation ladder and single-attempt guards.
 *
 * Recovery strategies (from light to heavy):
 * 1. max_tokens → escalate token limit (up to 3 times)
 * 2. max_tokens exhausted → inject continuation prompt
 * 3. prompt_too_long → reactive compact (once only)
 * 4. tool_error → retry with error feedback (up to 2 times)
 *
 * Each strategy has a guard to prevent infinite retry loops.
 */
public class ErrorRecovery {

    private static final Logger log = LoggerFactory.getLogger(ErrorRecovery.class);

    // ── Escalation counters ───────────────────────────────────────────
    private int maxTokensEscalations = 0;
    private int maxTokensRecoveries = 0;
    private int toolErrorRetries = 0;
    private boolean hasAttemptedReactiveCompact = false;
    private int totalTurns = 0;

    // ── Limits ────────────────────────────────────────────────────────
    private static final int MAX_ESCALATIONS = 3;
    private static final int MAX_RECOVERIES = 2;
    private static final int MAX_TOOL_RETRIES = 2;
    private static final int MAX_TOTAL_TURNS = 50;

    // ── Escalated token budget ────────────────────────────────────────
    private int currentMaxTokens = 4096;
    private static final int[] TOKEN_ESCALATION_STEPS = {8192, 16384, 32768};

    public void incrementTurn() {
        totalTurns++;
    }

    public int getCurrentMaxTokens() {
        return currentMaxTokens;
    }

    // ── Recovery decisions ────────────────────────────────────────────

    /**
     * Check if we should escalate max_tokens on a max_tokens stop_reason.
     */
    public boolean shouldEscalateMaxTokens() {
        return maxTokensEscalations < MAX_ESCALATIONS;
    }

    /**
     * Escalate: increase token budget and return new value.
     */
    public int escalateMaxTokens() {
        if (maxTokensEscalations < TOKEN_ESCALATION_STEPS.length) {
            currentMaxTokens = TOKEN_ESCALATION_STEPS[maxTokensEscalations];
        }
        maxTokensEscalations++;
        log.info("ErrorRecovery: max_tokens escalated to {} (attempt {}/{})",
                currentMaxTokens, maxTokensEscalations, MAX_ESCALATIONS);
        return currentMaxTokens;
    }

    /**
     * Check if we should inject a continuation prompt after exhausting escalations.
     */
    public boolean shouldInjectContinuation() {
        return maxTokensRecoveries < MAX_RECOVERIES && maxTokensEscalations >= MAX_ESCALATIONS;
    }

    /**
     * Inject continuation: tell the model to keep going from where it stopped.
     */
    public void markContinuationInjected() {
        maxTokensRecoveries++;
        log.info("ErrorRecovery: continuation prompt injected (recovery {}/{})",
                maxTokensRecoveries, MAX_RECOVERIES);
    }

    /**
     * Check if we should do a reactive compact (prompt too long).
     * Only allowed once to prevent death spiral.
     */
    public boolean shouldReactiveCompact() {
        return !hasAttemptedReactiveCompact;
    }

    public void markReactiveCompact() {
        hasAttemptedReactiveCompact = true;
        log.info("ErrorRecovery: reactive compact triggered (once-only guard set)");
    }

    /**
     * Check if we should retry after a tool execution error.
     */
    public boolean shouldRetryToolError() {
        return toolErrorRetries < MAX_TOOL_RETRIES;
    }

    public void markToolErrorRetry() {
        toolErrorRetries++;
        log.info("ErrorRecovery: tool error retry {}/{}", toolErrorRetries, MAX_TOOL_RETRIES);
    }

    // ── Terminal conditions ───────────────────────────────────────────

    /** Hard stop: too many total turns. */
    public boolean isMaxTurnsReached() {
        return totalTurns >= MAX_TOTAL_TURNS;
    }

    /** Hard stop: all recovery strategies exhausted on max_tokens. */
    public boolean isMaxTokensExhausted() {
        return maxTokensEscalations >= MAX_ESCALATIONS && maxTokensRecoveries >= MAX_RECOVERIES;
    }

    /** Hard stop: prompt too long and reactive compact already attempted. */
    public boolean isPromptTooLongExhausted() {
        return hasAttemptedReactiveCompact;
    }

    public String getRecoverySummary() {
        return String.format("turns=%d maxTokens(esc=%d/rec=%d) toolErr=%d compact=%s",
                totalTurns, maxTokensEscalations, maxTokensRecoveries,
                toolErrorRetries, hasAttemptedReactiveCompact);
    }
}
