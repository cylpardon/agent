package com.core.agent.memory;

import com.core.agent.config.AgentConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * Persistent cross-session memory. Stores project-specific memories in
 * .claude/memory/ directory. MEMORY.md is the index loaded at session start.
 * Topic files store detailed memories organized by category.
 */
@Component
public class MemoryManager {

    private static final Logger log = LoggerFactory.getLogger(MemoryManager.class);
    private static final int MEMORY_MAX_LINES = 200;

    private final Path memoryDir;
    private final Path indexFile;

    public MemoryManager(AgentConfig config) {
        this.memoryDir = Path.of(config.getWorkspace(), "memory");
        this.indexFile = memoryDir.resolve("MEMORY.md");
        init();
    }

    private void init() {
        try {
            Files.createDirectories(memoryDir);
            if (!Files.exists(indexFile)) {
                Files.writeString(indexFile, "# Agent Memory\n\n" +
                        "Memories persist across sessions. Organized by topic.\n");
            }
            log.info("MemoryManager initialized: {}", memoryDir);
        } catch (IOException e) {
            log.error("Failed to init memory directory: {}", e.getMessage());
        }
    }

    // ── Read ──────────────────────────────────────────────────────────

    /** Load MEMORY.md content for context injection at session start. */
    public String loadMemoryContext() {
        try {
            if (!Files.exists(indexFile)) return "";
            String content = Files.readString(indexFile);
            if (content.isBlank()) return "";
            return content;
        } catch (IOException e) {
            return "";
        }
    }

    /** List all topic files (excluding MEMORY.md). */
    public List<String> listTopics() {
        try {
            return Files.list(memoryDir)
                    .filter(Files::isRegularFile)
                    .map(p -> p.getFileName().toString())
                    .filter(n -> n.endsWith(".md") && !n.equals("MEMORY.md"))
                    .map(n -> n.replace(".md", ""))
                    .sorted()
                    .toList();
        } catch (IOException e) {
            return List.of();
        }
    }

    /** Read a specific topic file. */
    public String readTopic(String topic) {
        try {
            Path file = memoryDir.resolve(topic + ".md");
            if (!Files.exists(file)) return null;
            return Files.readString(file);
        } catch (IOException e) {
            return null;
        }
    }

    // ── Write ─────────────────────────────────────────────────────────

    /** Save a memory to MEMORY.md and create/update topic file. */
    public String save(String topic, String content) {
        try {
            // 1. Save/update topic file
            Path topicFile = memoryDir.resolve(topic + ".md");
            String timestamp = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
                    .format(Instant.now().atZone(ZoneId.systemDefault()));
            String entry = "- " + content + "  [" + timestamp + "]\n";

            if (Files.exists(topicFile)) {
                String existing = Files.readString(topicFile);
                if (existing.contains(content)) {
                    return "Memory already exists in " + topic;
                }
                Files.writeString(topicFile, existing + entry);
            } else {
                Files.writeString(topicFile, "# " + topic + "\n\n" + entry);
            }

            // 2. Update MEMORY.md index
            String index = Files.readString(indexFile);
            if (!index.contains("[" + topic + "]")) {
                // Add link to topic file
                String link = "\n- [" + topic + "](./" + topic + ".md): " +
                        (content.length() > 60 ? content.substring(0, 60) + "..." : content);
                // Insert before existing topics or at end
                Files.writeString(indexFile, index.stripTrailing() + link + "\n");
            }

            // 3. Enforce max lines
            enforceMaxLines();

            log.info("Memory saved: [{}] {}", topic, content);
            return "Memory saved to " + topic + ": " + content;
        } catch (IOException e) {
            log.error("Failed to save memory: {}", e.getMessage());
            return "Error saving memory: " + e.getMessage();
        }
    }

    /** Delete a topic and its index entry. */
    public String forget(String topic) {
        try {
            Path topicFile = memoryDir.resolve(topic + ".md");
            Files.deleteIfExists(topicFile);

            // Remove from index
            if (Files.exists(indexFile)) {
                List<String> lines = Files.readAllLines(indexFile);
                lines.removeIf(line -> line.contains("[" + topic + "]"));
                Files.writeString(indexFile, String.join("\n", lines) + "\n");
            }

            log.info("Memory forgotten: {}", topic);
            return "Forgot topic: " + topic;
        } catch (IOException e) {
            return "Error forgetting topic: " + e.getMessage();
        }
    }

    private void enforceMaxLines() throws IOException {
        List<String> lines = Files.readAllLines(indexFile);
        if (lines.size() > MEMORY_MAX_LINES) {
            // Keep first 5 (header) + last 195 lines
            List<String> trimmed = new ArrayList<>(lines.subList(0, 5));
            trimmed.addAll(lines.subList(lines.size() - (MEMORY_MAX_LINES - 5), lines.size()));
            Files.writeString(indexFile, String.join("\n", trimmed) + "\n");
            log.info("MEMORY.md trimmed to {} lines", MEMORY_MAX_LINES);
        }
    }
}
