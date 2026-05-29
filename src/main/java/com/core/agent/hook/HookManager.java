package com.core.agent.hook;

import com.core.agent.config.AgentConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.TimeUnit;

/**
 * Manages hook lifecycle: loads config from .claude/hooks.json,
 * fires matching hooks at lifecycle events.
 * <p>
 * Exit code convention:
 * - 0 = success (optional stdout provides JSON for advanced control)
 * - 2 = BLOCK (blocks the tool execution, stderr shown to model)
 * - other = non-blocking error
 */
@Component
public class HookManager {

    private static final Logger log = LoggerFactory.getLogger(HookManager.class);
    private static final int HOOK_TIMEOUT_SECONDS = 30;

    private final List<HookConfig> hooks = new ArrayList<>();
    private final Path configPath;

    public HookManager(AgentConfig config) {
        this.configPath = Path.of(config.getWorkspace(), ".claude", "hooks.json");
        loadConfig();
    }

    // ── Config loading ────────────────────────────────────────────────

    private void loadConfig() {
        if (!Files.exists(configPath)) {
            // Also try classpath fallback
            try {
                var is = getClass().getClassLoader().getResourceAsStream("hooks.json");
                if (is != null) {
                    String raw = new String(is.readAllBytes());
                    parseConfig(raw);
                    log.info("HookManager loaded {} hooks from classpath", hooks.size());
                    return;
                }
            } catch (IOException ignored) {}
            log.info("HookManager: no hooks configured (create .claude/hooks.json to enable)");
            return;
        }

        try {
            String raw = Files.readString(configPath);
            parseConfig(raw);
            log.info("HookManager loaded {} hooks from {}", hooks.size(), configPath);
        } catch (IOException e) {
            log.error("Failed to load hooks config: {}", e.getMessage());
        }
    }

    public void reload() {
        hooks.clear();
        loadConfig();
    }

    @SuppressWarnings("unchecked")
    private void parseConfig(String raw) {
        // Simple JSON parsing (zero-dependency)
        int hooksIdx = raw.indexOf("\"hooks\"");
        if (hooksIdx < 0) return;

        int objStart = raw.indexOf("{", hooksIdx);
        if (objStart < 0) return;
        int objEnd = findMatchingBrace(raw, objStart);
        if (objEnd < 0) return;
        String hooksObj = raw.substring(objStart + 1, objEnd);

        // Parse each event entry: "PreToolUse": [{...}, {...}]
        for (HookEvent event : HookEvent.values()) {
            String key = "\"" + event.name() + "\"";
            int eventIdx = hooksObj.indexOf(key);
            if (eventIdx < 0) continue;

            int arrStart = hooksObj.indexOf("[", eventIdx);
            if (arrStart < 0) continue;
            int arrEnd = findMatchingBrace(hooksObj, arrStart);
            if (arrEnd < 0) continue;
            String arrContent = hooksObj.substring(arrStart + 1, arrEnd);

            // Parse each hook object in the array
            int pos = 0;
            while ((pos = arrContent.indexOf("{", pos)) >= 0) {
                int end = findMatchingBrace(arrContent, pos);
                if (end < 0) break;
                String hookObj = arrContent.substring(pos + 1, end);

                String matcher = extractString(hookObj, "matcher");
                String command = extractString(hookObj, "command");
                boolean async = extractBoolean(hookObj, "async");

                if (command != null && !command.isBlank()) {
                    hooks.add(new HookConfig(event, matcher != null ? matcher : "*", command, async));
                }
                pos = end + 1;
            }
        }
    }

    // ── Hook execution ────────────────────────────────────────────────

    /**
     * Fire all matching hooks for an event. Returns a list of blocking messages (if any).
     */
    public List<String> fire(HookEvent event, String toolName, Map<String, Object> input) {
        List<String> blocks = new ArrayList<>();
        int matched = 0;

        for (HookConfig hc : hooks) {
            if (hc.getEvent() != event) continue;
            if (!hc.getMatcher().matches(toolName != null ? toolName : "")) continue;
            matched++;

            log.info("[Hook] {}({}) → {}", event, toolName, hc.getCommand());

            HookResult result = executeCommand(hc.getCommand(), event, toolName, input, hc.isAsync());
            if (result == null) continue; // async, no result yet

            if (result.isBlocking()) {
                String msg = "BLOCKED by hook [" + hc.getMatcher() + "] " + event
                        + ": " + result.getBlockMessage();
                log.warn(msg);
                blocks.add(msg);
            } else if (result.getExitCode() == 0) {
                log.info("[Hook] {} {} ✓ passed", event, hc.getMatcher());
            } else {
                log.warn("[Hook] {} {} ✗ exit={}", event, hc.getMatcher(), result.getExitCode());
            }
        }

        if (matched > 0) {
            log.info("[Hook] {} total {} matched, {} blocks", event, matched, blocks.size());
        }
        return blocks;
    }

    private HookResult executeCommand(String command, HookEvent event, String toolName,
                                       Map<String, Object> input, boolean async) {
        if (async) {
            Thread t = new Thread(() -> executeCommandSync(command, event, toolName, input));
            t.setDaemon(true);
            t.start();
            return null;
        }
        return executeCommandSync(command, event, toolName, input);
    }

    private HookResult executeCommandSync(String command, HookEvent event, String toolName,
                                           Map<String, Object> input) {
        try {
            ProcessBuilder pb = new ProcessBuilder("bash", "-c", command);
            pb.redirectErrorStream(false);

            // Inject env vars for hook context
            Map<String, String> env = pb.environment();
            env.put("CLAUDE_HOOK_EVENT", event.name());
            env.put("CLAUDE_TOOL_NAME", toolName != null ? toolName : "");
            if (input != null) {
                env.put("CLAUDE_TOOL_INPUT", toJson(input));
            }

            Process process = pb.start();
            boolean finished = process.waitFor(HOOK_TIMEOUT_SECONDS, TimeUnit.SECONDS);

            if (!finished) {
                process.destroyForcibly();
                return new HookResult(-1, "", "Hook timed out after " + HOOK_TIMEOUT_SECONDS + "s");
            }

            String stdout = new String(process.getInputStream().readAllBytes()).stripTrailing();
            String stderr = new String(process.getErrorStream().readAllBytes()).stripTrailing();
            int exitCode = process.exitValue();

            return new HookResult(exitCode, stdout, stderr);
        } catch (IOException e) {
            log.error("Hook execution error: {}", e.getMessage());
            return new HookResult(-1, "", e.getMessage());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return new HookResult(-1, "", "Interrupted");
        }
    }

    // ── JSON helpers ──────────────────────────────────────────────────

    private String toJson(Map<String, Object> map) {
        StringBuilder sb = new StringBuilder("{");
        boolean first = true;
        for (Map.Entry<String, Object> e : map.entrySet()) {
            if (!first) sb.append(",");
            first = false;
            sb.append("\"").append(e.getKey()).append("\":");
            Object v = e.getValue();
            if (v instanceof String s) {
                sb.append("\"").append(esc(s)).append("\"");
            } else if (v instanceof Number || v instanceof Boolean) {
                sb.append(v);
            } else {
                sb.append("\"").append(esc(String.valueOf(v))).append("\"");
            }
        }
        sb.append("}");
        return sb.toString();
    }

    private int findMatchingBrace(String s, int openIdx) {
        char open = s.charAt(openIdx);
        char close = open == '{' ? '}' : ']';
        int depth = 1;
        boolean inString = false;
        for (int i = openIdx + 1; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '"' && (i == 0 || s.charAt(i - 1) != '\\')) inString = !inString;
            if (inString) continue;
            if (c == open) depth++;
            if (c == close) { depth--; if (depth == 0) return i; }
        }
        return -1;
    }

    private String extractString(String json, String key) {
        int idx = json.indexOf("\"" + key + "\":");
        if (idx < 0) return null;
        int start = json.indexOf("\"", idx + key.length() + 3) + 1;
        if (start <= 0) return null;
        int end = start;
        while (end < json.length()) {
            char c = json.charAt(end);
            if (c == '"' && json.charAt(end - 1) != '\\') break;
            end++;
        }
        return json.substring(start, end).replace("\\\"", "\"");
    }

    private boolean extractBoolean(String json, String key) {
        String s = extractString(json, key);
        return "true".equals(s);
    }

    private String esc(String s) {
        return s.replace("\\", "\\\\").replace("\"", "\\\"");
    }

    public int getHookCount() { return hooks.size(); }
    public List<HookConfig> getHooks() { return new ArrayList<>(hooks); }
}
