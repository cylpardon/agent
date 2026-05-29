package com.core.agent.prompt;

import com.core.agent.config.AgentConfig;
import com.core.agent.service.SkillRegistry;
import com.core.agent.memory.MemoryManager;
import org.springframework.stereotype.Component;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;

/**
 * S10: Modular system prompt assembly pipeline.
 *
 * Assembles the system prompt from 6 independent modules,
 * with a clear static/dynamic boundary for cache-awareness.
 *
 * <pre>
 *   [STATIC — cached across rounds]
 *   + core       : agent identity & rules
 *   + tools      : tool usage guidelines
 *   + skills     : available skills metadata (from SkillRegistry)
 *   + memory     : persistent cross-session knowledge (from MemoryManager)
 *   + claude_md  : project-level instructions (CLAUDE.md)
 *   ── DYNAMIC BOUNDARY ──
 *   [DYNAMIC — refreshed each session]
 *   + dynamic    : date, platform, workspace, git status
 * </pre>
 */
@Component
public class SystemPromptBuilder {

    private final AgentConfig config;
    private final SkillRegistry skillRegistry;
    private final MemoryManager memoryManager;
    private final String staticPrefix; // cached across rounds

    public SystemPromptBuilder(AgentConfig config, SkillRegistry skillRegistry,
                               MemoryManager memoryManager) {
        this.config = config;
        this.skillRegistry = skillRegistry;
        this.memoryManager = memoryManager;
        this.staticPrefix = buildStaticPrefix();
    }

    // ── Public API ────────────────────────────────────────────────────

    /** Build the full system prompt for a session. */
    public String build() {
        StringBuilder sb = new StringBuilder(staticPrefix);
        sb.append(buildDynamic());
        return sb.toString();
    }

    /** Rebuild the static prefix (called when skills/memory change). */
    public void refresh() {
        // staticPrefix is final; for now, re-construction handles this
    }

    // ── Module 1: Core Identity ───────────────────────────────────────

    private String buildCore() {
        return """
                You are an AI coding agent. You help users with software engineering tasks:
                reading code, writing code, debugging, refactoring, and explaining.

                # Principles
                - Be concise. Prefer short, direct answers.
                - Read code before modifying it. Never guess.
                - Use dedicated tools (read_file, write_file, edit_file) instead of raw bash when possible.
                - Only make changes directly requested. Don't refactor or "improve" unrelated code.
                - If unsure, ask before acting.
                - Never skip safety checks. Validate paths, block dangerous commands.

                # Communication
                - Use Github-flavored markdown for formatting.
                - Reference code locations as file_path:line_number.
                """
                .stripIndent();
    }

    // ── Module 2: Tools ───────────────────────────────────────────────

    private String buildTools() {
        return """
                # Tools
                You have access to tools for reading, writing, editing files,
                executing bash commands, querying weather and location,
                managing persistent tasks, spawning sub-agents and teammates,
                loading skills, saving memories, and running background tasks.

                Use the most appropriate tool for each task:
                - read_file, write_file, edit_file for file operations
                - bash for shell commands
                - todo for planning steps within a session
                - task for delegating work to a sub-agent
                - task_create/update/list/get for persistent multi-step work
                - team_spawn/send/inbox for multi-agent collaboration
                - load_skill before performing specialized work
                - memory_save to persist important information across sessions
                - background_run for long-running commands
                - compact when the conversation gets too long
                """
                .stripIndent();
    }

    // ── Module 3: Skills ──────────────────────────────────────────────

    private String buildSkills() {
        if (skillRegistry.isEmpty()) return "";
        return "# Available Skills\n" + skillRegistry.listMetadata();
    }

    // ── Module 4: Memory ──────────────────────────────────────────────

    private String buildMemory() {
        String ctx = memoryManager.loadMemoryContext();
        if (ctx.isBlank()) return "";
        return "\n# Persistent Memory\n" + ctx;
    }

    // ── Module 5: CLAUDE.md ───────────────────────────────────────────

    private String buildClaudeMd() {
        try {
            Path claudeMd = Path.of(config.getWorkspace(), "CLAUDE.md");
            if (Files.exists(claudeMd)) {
                String content = Files.readString(claudeMd);
                // Limit CLAUDE.md to reasonable size for system prompt
                if (content.length() > 10000) {
                    content = content.substring(0, 10000) + "\n... [truncated]";
                }
                return "\n# Project Instructions (CLAUDE.md)\n" + content;
            }
        } catch (Exception ignored) {}
        return "";
    }

    // ── Module 6: Dynamic Context ─────────────────────────────────────

    private String buildDynamic() {
        String date = DateTimeFormatter.ofPattern("yyyy-MM-dd")
                .format(ZonedDateTime.now(ZoneId.of("Asia/Shanghai")));
        String os = System.getProperty("os.name") + " " + System.getProperty("os.version");
        String ws = config.getWorkspace();

        return String.format("""
                \n# Environment
                - Today's date: %s
                - Operating system: %s
                - Workspace: %s
                """, date, os, ws);
    }

    // ── Static prefix builder ─────────────────────────────────────────

    private String buildStaticPrefix() {
        StringBuilder sb = new StringBuilder();
        sb.append(buildCore()).append("\n");
        sb.append(buildTools()).append("\n");
        String skills = buildSkills();
        if (!skills.isBlank()) sb.append(skills).append("\n");
        String memory = buildMemory();
        if (!memory.isBlank()) sb.append(memory).append("\n");
        String claudeMd = buildClaudeMd();
        if (!claudeMd.isBlank()) sb.append(claudeMd).append("\n");
        return sb.toString();
    }
}
