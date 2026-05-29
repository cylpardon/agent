package com.core.agent.team;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;

/**
 * Persistent team configuration stored in .team/config.json.
 * Records teammate name, role, and status so the team can be recovered after restart.
 */
public class TeamConfig {

    private static final Logger log = LoggerFactory.getLogger(TeamConfig.class);

    private final List<Member> teammates = new ArrayList<>();

    public List<Member> getTeammates() {
        return teammates;
    }

    public void addTeammate(Member member) {
        teammates.add(member);
    }

    // ── Inner class ───────────────────────────────────────────────────

    public static class Member {
        public enum Status { idle, working, shutdown }

        private String name;
        private String role;
        private Status status;

        public Member() {}

        public Member(String name, String role, Status status) {
            this.name = name;
            this.role = role;
            this.status = status;
        }

        public String getName() { return name; }
        public void setName(String name) { this.name = name; }
        public String getRole() { return role; }
        public void setRole(String role) { this.role = role; }
        public Status getStatus() { return status; }
        public void setStatus(Status status) { this.status = status; }
    }

    // ── Static load/save ──────────────────────────────────────────────

    /**
     * Load team config from .team/config.json. Returns an empty config if file doesn't exist.
     */
    public static TeamConfig load(Path configPath) {
        TeamConfig config = new TeamConfig();
        if (!Files.exists(configPath)) {
            return config;
        }
        try {
            String json = Files.readString(configPath);
            // Parse teammates array
            int arrIdx = json.indexOf("\"teammates\":");
            if (arrIdx < 0) return config;
            int arrStart = json.indexOf("[", arrIdx);
            int arrEnd = json.lastIndexOf("]");
            if (arrStart < 0 || arrEnd < 0) return config;

            String arrBody = json.substring(arrStart + 1, arrEnd);
            // Split by "}," or "}"  (simple approach — split by "}," then clean)
            String[] parts = arrBody.split("\\},");
            for (String part : parts) {
                part = part.trim();
                if (part.isEmpty()) continue;
                if (!part.endsWith("}")) part = part + "}";

                String name = extractString(part, "name");
                String role = extractString(part, "role");
                String statusStr = extractString(part, "status");

                if (name.isEmpty()) continue;

                Member.Status status = Member.Status.idle;
                try { status = Member.Status.valueOf(statusStr); }
                catch (IllegalArgumentException e) { /* keep default */ }

                config.addTeammate(new Member(name, role, status));
            }
            log.info("TeamConfig loaded: {} teammates from {}", config.teammates.size(), configPath);
        } catch (IOException e) {
            log.warn("Failed to load team config from {}: {}", configPath, e.getMessage());
        }
        return config;
    }

    /**
     * Save team config to .team/config.json using temp-file + atomic move to prevent corruption.
     */
    public static void save(TeamConfig config, Path configPath) {
        try {
            Files.createDirectories(configPath.getParent());

            StringBuilder sb = new StringBuilder();
            sb.append("{\n  \"teammates\": [\n");
            List<Member> members = config.getTeammates();
            for (int i = 0; i < members.size(); i++) {
                Member m = members.get(i);
                sb.append("    {\"name\":\"").append(esc(m.getName())).append("\"");
                sb.append(",\"role\":\"").append(esc(m.getRole() != null ? m.getRole() : "")).append("\"");
                sb.append(",\"status\":\"").append(m.getStatus() != null ? m.getStatus().name() : "idle").append("\"}");
                if (i < members.size() - 1) sb.append(",");
                sb.append("\n");
            }
            sb.append("  ]\n}");
            String json = sb.toString();

            // Atomic write: temp file → move
            Path tempFile = configPath.resolveSibling(configPath.getFileName() + ".tmp");
            Files.writeString(tempFile, json);
            Files.move(tempFile, configPath, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);

            log.debug("TeamConfig saved: {} teammates to {}", members.size(), configPath);
        } catch (IOException e) {
            log.error("Failed to save team config to {}: {}", configPath, e.getMessage());
        }
    }

    // ── JSON helpers (matching TaskFileManager pattern) ───────────────

    private static String esc(String s) {
        if (s == null) return "";
        return s.replace("\\", "\\\\")
                .replace("\"", "\\\"")
                .replace("\n", "\\n")
                .replace("\r", "\\r")
                .replace("\t", "\\t");
    }

    private static String extractString(String json, String key) {
        int idx = json.indexOf("\"" + key + "\":");
        if (idx < 0) return "";
        int start = json.indexOf("\"", idx + key.length() + 3) + 1;
        int end = json.indexOf("\"", start);
        if (start <= 0 || end < 0) return "";
        return json.substring(start, end);
    }
}
