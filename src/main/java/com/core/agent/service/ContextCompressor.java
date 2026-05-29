package com.core.agent.service;

import com.core.agent.config.AgentConfig;
import com.core.agent.model.ContentBlock;
import com.core.agent.model.LLMResponse;
import com.core.agent.model.Message;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.*;

/**
 * Three-layer context compression pipeline (matches Python S06).
 *
 * Layer 1 — micro_compact: silently replaces old tool_results with placeholders
 * Layer 2 — auto_compact: triggered at ~50k tokens, saves transcript + summarizes
 * Layer 3 — compact tool: model-triggered manual compression
 */
@Component
public class ContextCompressor {

    private static final Logger log = LoggerFactory.getLogger(ContextCompressor.class);
    private static final int KEEP_RECENT = 3;
    private static final int TOKEN_THRESHOLD = 50000;
    private static final int CONTENT_MIN_CHARS = 100;
    private static final Set<String> PRESERVE_RESULT_TOOLS = Set.of("read_file");

    private final AgentConfig config;
    private final LLMClient llmClient;
    private final Path transcriptDir;

    public ContextCompressor(AgentConfig config, LLMClient llmClient) {
        this.config = config;
        this.llmClient = llmClient;
        this.transcriptDir = Path.of(config.getWorkspace(), ".transcripts");
    }

    // ── Layer 1: micro_compact ────────────────────────────────────────

    /**
     * Replace old tool_result content (>KEEP_RECENT turns ago, >CONTENT_MIN_CHARS chars)
     * with "[Previous: used {tool_name}]" placeholders.
     * Preserves read_file results (reference material).
     */
    public void microCompact(List<Message> messages) {
        // Build tool_use_id → tool_name map from assistant messages
        Map<String, String> toolNameMap = new LinkedHashMap<>();
        for (Message msg : messages) {
            if ("assistant".equals(msg.getRole()) && msg.getContent() instanceof List) {
                @SuppressWarnings("unchecked")
                List<Map<String, Object>> blocks = (List<Map<String, Object>>) msg.getContent();
                for (Map<String, Object> block : blocks) {
                    if ("tool_use".equals(block.get("type"))) {
                        String id = (String) block.get("id");
                        String name = (String) block.get("name");
                        if (id != null && name != null) {
                            toolNameMap.put(id, name);
                        }
                    }
                }
            }
        }

        // Collect all tool_result positions (messageIndex, blockIndex)
        record ResultPos(int msgIdx, int blockIdx) {}
        List<ResultPos> resultPositions = new ArrayList<>();

        for (int i = 0; i < messages.size(); i++) {
            Message msg = messages.get(i);
            if ("user".equals(msg.getRole()) && msg.getContent() instanceof List) {
                @SuppressWarnings("unchecked")
                List<Map<String, Object>> blocks = (List<Map<String, Object>>) msg.getContent();
                for (int j = 0; j < blocks.size(); j++) {
                    if ("tool_result".equals(blocks.get(j).get("type"))) {
                        resultPositions.add(new ResultPos(i, j));
                    }
                }
            }
        }

        // Keep last KEEP_RECENT, compress the rest
        int compressCount = resultPositions.size() - KEEP_RECENT;
        if (compressCount <= 0) return;

        for (int k = 0; k < compressCount; k++) {
            ResultPos pos = resultPositions.get(k);
            @SuppressWarnings("unchecked")
            List<Map<String, Object>> blocks = (List<Map<String, Object>>) messages.get(pos.msgIdx).getContent();
            Map<String, Object> result = blocks.get(pos.blockIdx);

            Object contentObj = result.get("content");
            if (!(contentObj instanceof String content)) continue;
            if (content.length() <= CONTENT_MIN_CHARS) continue;

            String toolUseId = (String) result.get("tool_use_id");
            String toolName = toolNameMap.getOrDefault(toolUseId, "unknown");
            if (PRESERVE_RESULT_TOOLS.contains(toolName)) continue;

            result.put("content", "[Previous: used " + toolName + "]");
        }

        if (compressCount > 0) {
            log.info("micro_compact: compressed {} old tool_results ({} total)", compressCount, resultPositions.size());
        }
    }

    // ── Token estimation ──────────────────────────────────────────────

    public int estimateTokens(List<Message> messages) {
        return messages.toString().length() / 4;
    }

    public boolean shouldAutoCompact(List<Message> messages) {
        return estimateTokens(messages) > TOKEN_THRESHOLD;
    }

    // ── Layer 2 & 3: auto_compact ─────────────────────────────────────

    /**
     * Save full transcript to .transcripts/, ask LLM to summarize,
     * replace all messages with the summary.
     */
    public void autoCompact(List<Message> messages) {
        log.info("auto_compact triggered ({} tokens est.)", estimateTokens(messages));

        // Step 1: Save transcript to disk
        try {
            Files.createDirectories(transcriptDir);
            String filename = "transcript_" + Instant.now().toEpochMilli() + ".jsonl";
            Path transcriptPath = transcriptDir.resolve(filename);

            StringBuilder sb = new StringBuilder();
            for (Message msg : messages) {
                sb.append(toJson(msg)).append("\n");
            }
            Files.writeString(transcriptPath, sb.toString());
            log.info("Transcript saved to {}", transcriptPath);
        } catch (IOException e) {
            log.error("Failed to save transcript: {}", e.getMessage());
        }

        // Step 2: Ask LLM to summarize
        String conversationText = messages.toString();
        // Take last ~80k chars to avoid blowing the summary request itself
        if (conversationText.length() > 80000) {
            conversationText = conversationText.substring(conversationText.length() - 80000);
        }

        try {
            List<Message> summaryRequest = List.of(
                    new Message("user",
                            "Summarize this conversation for continuity. Include:\n" +
                            "1) What was accomplished so far,\n" +
                            "2) Current state / work in progress,\n" +
                            "3) Key decisions made.\n" +
                            "Be concise but preserve critical details.\n\n" +
                            "=== CONVERSATION ===\n" + conversationText)
            );

            LLMResponse response = llmClient.chat(summaryRequest, List.of());
            String summary = "";
            if (response.getContent() != null) {
                for (ContentBlock block : response.getContent()) {
                    if ("text".equals(block.getType()) && block.getText() != null) {
                        summary = block.getText();
                    }
                }
            }

            // Step 3: Replace messages with summary
            messages.clear();
            messages.add(new Message("user",
                    "[Conversation compressed. Transcript saved to .transcripts/]\n\n" + summary));
            messages.add(new Message("assistant",
                    "Understood. I have the context from the summary. Continuing."));

            log.info("auto_compact complete: context reset to {} chars of summary", summary.length());
        } catch (Exception e) {
            log.error("auto_compact summary failed: {}", e.getMessage());
        }
    }

    // ── helpers ───────────────────────────────────────────────────────

    @SuppressWarnings("unchecked")
    private String toJson(Message msg) {
        // Simple JSON serialization to avoid Jackson dependency in compressor
        StringBuilder sb = new StringBuilder();
        sb.append("{\"role\":\"").append(msg.getRole()).append("\",\"content\":");
        Object content = msg.getContent();
        if (content instanceof String s) {
            sb.append("\"").append(escapeJson(s)).append("\"");
        } else if (content instanceof List) {
            sb.append("[");
            List<Map<String, Object>> blocks = (List<Map<String, Object>>) content;
            for (int i = 0; i < blocks.size(); i++) {
                if (i > 0) sb.append(",");
                sb.append(mapToJson(blocks.get(i)));
            }
            sb.append("]");
        }
        sb.append("}");
        return sb.toString();
    }

    private String mapToJson(Map<String, Object> map) {
        StringBuilder sb = new StringBuilder("{");
        boolean first = true;
        for (Map.Entry<String, Object> e : map.entrySet()) {
            if (!first) sb.append(",");
            first = false;
            sb.append("\"").append(e.getKey()).append("\":");
            Object v = e.getValue();
            if (v instanceof String s) {
                sb.append("\"").append(escapeJson(s)).append("\"");
            } else if (v instanceof Number || v instanceof Boolean) {
                sb.append(v);
            } else if (v instanceof Map) {
                @SuppressWarnings("unchecked")
                Map<String, Object> nested = (Map<String, Object>) v;
                sb.append(mapToJson(nested));
            } else {
                sb.append("\"").append(escapeJson(String.valueOf(v))).append("\"");
            }
        }
        sb.append("}");
        return sb.toString();
    }

    private String escapeJson(String s) {
        return s.replace("\\", "\\\\")
                .replace("\"", "\\\"")
                .replace("\n", "\\n")
                .replace("\r", "\\r")
                .replace("\t", "\\t");
    }
}
