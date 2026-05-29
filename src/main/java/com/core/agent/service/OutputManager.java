package com.core.agent.service;

import com.core.agent.config.AgentConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;

/**
 * Manages large tool outputs: saves full content to disk (.outputs/),
 * returns a preview for the LLM context.
 * <p>
 * Prevents token budget blow-up from large bash outputs, file reads, etc.
 */
@Component
public class OutputManager {

    private static final Logger log = LoggerFactory.getLogger(OutputManager.class);
    private static final int PREVIEW_CHARS = 500;
    private static final int LARGE_OUTPUT_THRESHOLD = 2000; // chars, above this → save to disk

    private final Path outputDir;

    public OutputManager(AgentConfig config) {
        this.outputDir = Path.of(config.getWorkspace(), ".outputs");
        try { Files.createDirectories(outputDir); } catch (IOException ignored) {}
    }

    /**
     * Check and potentially transform a tool result.
     * If the output is large, save full to disk and return a preview.
     * If small, return as-is.
     */
    public String wrap(String toolName, String rawOutput) {
        if (rawOutput == null || rawOutput.length() <= LARGE_OUTPUT_THRESHOLD) {
            return rawOutput;
        }

        // Generate filename: {timestamp}_{tool}.txt
        String filename = Instant.now().toEpochMilli() + "_" + toolName + ".txt";
        Path file = outputDir.resolve(filename);

        try {
            Files.writeString(file, rawOutput);
            log.info("OutputManager: saved {} chars of '{}' output to {}",
                    rawOutput.length(), toolName, filename);
        } catch (IOException e) {
            log.error("OutputManager: failed to save output: {}", e.getMessage());
            return rawOutput; // fallback: return full output if save fails
        }

        // Build preview
        String preview = rawOutput.substring(0, Math.min(PREVIEW_CHARS, rawOutput.length()));
        if (rawOutput.length() > PREVIEW_CHARS) {
            preview += "\n... [truncated]";
        }

        return String.format("""
                        [Output: %,d chars — full output saved to .outputs/%s]

                        %s
                        """,
                rawOutput.length(), filename, preview);
    }
}
