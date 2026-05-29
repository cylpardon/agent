package com.core.agent.service;

import com.core.agent.config.AgentConfig;
import com.core.agent.model.PersistentTask;
import com.core.agent.model.PersistentTask.Status;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * File-based persistent task manager — survives compression and restarts.
 * Stores each task as a JSON file in .tasks/ directory.
 * Auto-propagates dependency unlocks when tasks complete.
 */
@Component
public class TaskFileManager {

    private static final Logger log = LoggerFactory.getLogger(TaskFileManager.class);

    private final Path tasksDir;
    private final AtomicInteger nextId = new AtomicInteger(1);
    private final Map<Integer, PersistentTask> cache = new ConcurrentHashMap<>();

    public TaskFileManager(AgentConfig config) {
        this.tasksDir = Path.of(config.getWorkspace(), ".tasks");
        init();
    }

    private void init() {
        try {
            Files.createDirectories(tasksDir);
            try (var files = Files.list(tasksDir)) {
                files.filter(f -> f.toString().endsWith(".json"))
                        .forEach(f -> {
                            try {
                                PersistentTask task = parseTask(Files.readString(f));
                                if (task != null) {
                                    cache.put(task.getId(), task);
                                    if (task.getId() >= nextId.get()) {
                                        nextId.set(task.getId() + 1);
                                    }
                                }
                            } catch (IOException e) {
                                log.warn("Failed to load task file: {}", f);
                            }
                        });
            }
            log.info("TaskFileManager initialized: {} tasks in {}", cache.size(), tasksDir);
        } catch (IOException e) {
            log.error("Failed to init tasks directory: {}", e.getMessage());
        }
    }

    // ── CRUD ──────────────────────────────────────────────────────────

    public PersistentTask create(String subject, String description, List<Integer> blockedBy) {
        int id = nextId.getAndIncrement();
        PersistentTask task = new PersistentTask(id, subject, description);
        if (blockedBy != null) task.setBlockedBy(blockedBy);
        save(task);
        cache.put(id, task);
        log.info("Task #{} created: {}", id, subject);
        return task;
    }

    public PersistentTask update(int taskId, String status, List<Integer> addBlockedBy,
                                  List<Integer> removeBlockedBy) {
        PersistentTask task = cache.get(taskId);
        if (task == null) {
            return null;
        }

        if (status != null && !status.isBlank()) {
            try {
                Status oldStatus = task.getStatus();
                task.setStatus(Status.valueOf(status));
                // Auto-clear dependencies when task completes
                if (task.getStatus() == Status.completed && oldStatus != Status.completed) {
                    clearDependency(taskId);
                }
            } catch (IllegalArgumentException e) {
                // Invalid status, ignore
            }
        }

        if (addBlockedBy != null) {
            for (int bid : addBlockedBy) {
                if (!task.getBlockedBy().contains(bid)) {
                    task.getBlockedBy().add(bid);
                }
            }
        }

        if (removeBlockedBy != null) {
            task.getBlockedBy().removeAll(removeBlockedBy);
        }

        save(task);
        cache.put(taskId, task);
        log.info("Task #{} updated: status={}", taskId, task.getStatus());
        return task;
    }

    public PersistentTask get(int taskId) {
        return cache.get(taskId);
    }

    public Collection<PersistentTask> listAll() {
        return new ArrayList<>(cache.values());
    }

    public void delete(int taskId) {
        PersistentTask task = cache.remove(taskId);
        if (task != null) {
            try {
                Files.deleteIfExists(taskFile(taskId));
            } catch (IOException e) {
                log.warn("Failed to delete task file: {}", taskId);
            }
        }
    }

    // ── Dependency propagation ────────────────────────────────────────

    /**
     * When a task completes, remove it from all other tasks' blockedBy lists.
     */
    private void clearDependency(int completedId) {
        for (PersistentTask task : cache.values()) {
            if (task.getBlockedBy().contains(completedId)) {
                task.getBlockedBy().remove(Integer.valueOf(completedId));
                save(task);
                log.info("Task #{} unblocked: removed dependency on completed task #{}",
                        task.getId(), completedId);
            }
        }
    }

    // ── Persistence ───────────────────────────────────────────────────

    private void save(PersistentTask task) {
        try {
            Files.writeString(taskFile(task.getId()), serializeTask(task));
        } catch (IOException e) {
            log.error("Failed to save task #{}: {}", task.getId(), e.getMessage());
        }
    }

    private Path taskFile(int id) {
        return tasksDir.resolve("task_" + id + ".json");
    }

    // ── Manual JSON (zero-dependency) ──────────────────────────────────

    private String serializeTask(PersistentTask t) {
        StringBuilder sb = new StringBuilder();
        sb.append("{\n");
        sb.append("  \"id\": ").append(t.getId()).append(",\n");
        sb.append("  \"subject\": \"").append(esc(t.getSubject())).append("\",\n");
        sb.append("  \"description\": \"").append(esc(t.getDescription() != null ? t.getDescription() : "")).append("\",\n");
        sb.append("  \"status\": \"").append(t.getStatus().name()).append("\",\n");
        sb.append("  \"blockedBy\": ").append(intListToJson(t.getBlockedBy())).append(",\n");
        sb.append("  \"owner\": \"").append(esc(t.getOwner() != null ? t.getOwner() : "")).append("\",\n");
        sb.append("  \"activeForm\": \"").append(esc(t.getActiveForm() != null ? t.getActiveForm() : "")).append("\"\n");
        sb.append("}");
        return sb.toString();
    }

    private PersistentTask parseTask(String json) {
        try {
            PersistentTask t = new PersistentTask();
            t.setId(extractInt(json, "id"));
            t.setSubject(extractString(json, "subject"));
            t.setDescription(extractString(json, "description"));
            String statusStr = extractString(json, "status");
            if (statusStr != null) {
                try { t.setStatus(Status.valueOf(statusStr)); } catch (IllegalArgumentException ignored) {}
            }
            t.setBlockedBy(extractIntList(json, "blockedBy"));
            t.setOwner(extractString(json, "owner"));
            t.setActiveForm(extractString(json, "activeForm"));
            return t;
        } catch (Exception e) {
            log.warn("Failed to parse task JSON: {}", e.getMessage());
            return null;
        }
    }

    private String intListToJson(List<Integer> list) {
        if (list == null || list.isEmpty()) return "[]";
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < list.size(); i++) {
            if (i > 0) sb.append(", ");
            sb.append(list.get(i));
        }
        sb.append("]");
        return sb.toString();
    }

    private String extractString(String json, String key) {
        int idx = json.indexOf("\"" + key + "\":");
        if (idx < 0) return "";
        int start = json.indexOf("\"", idx + key.length() + 3) + 1;
        int end = json.indexOf("\"", start);
        if (start <= 0 || end < 0) return "";
        return json.substring(start, end);
    }

    private int extractInt(String json, String key) {
        int idx = json.indexOf("\"" + key + "\":");
        if (idx < 0) return 0;
        int start = idx + key.length() + 3;
        // skip whitespace
        while (start < json.length() && (json.charAt(start) == ' ' || json.charAt(start) == '\n')) start++;
        int end = start;
        while (end < json.length() && (Character.isDigit(json.charAt(end)) || json.charAt(end) == '-')) end++;
        if (end == start) return 0;
        return Integer.parseInt(json.substring(start, end));
    }

    private List<Integer> extractIntList(String json, String key) {
        List<Integer> result = new ArrayList<>();
        int idx = json.indexOf("\"" + key + "\":");
        if (idx < 0) return result;
        int start = json.indexOf("[", idx);
        int end = json.indexOf("]", start);
        if (start < 0 || end < 0) return result;
        String inner = json.substring(start + 1, end);
        for (String s : inner.split(",")) {
            String trimmed = s.trim();
            if (!trimmed.isEmpty()) {
                try { result.add(Integer.parseInt(trimmed)); } catch (NumberFormatException ignored) {}
            }
        }
        return result;
    }

    private String esc(String s) {
        if (s == null) return "";
        return s.replace("\\", "\\\\")
                .replace("\"", "\\\"")
                .replace("\n", "\\n")
                .replace("\r", "\\r")
                .replace("\t", "\\t");
    }

    // ── Render ────────────────────────────────────────────────────────

    public String renderAll() {
        Collection<PersistentTask> tasks = listAll();
        if (tasks.isEmpty()) {
            return "No tasks.";
        }

        StringBuilder sb = new StringBuilder();
        long completed = 0;
        long total = 0;

        // Sort by id
        List<PersistentTask> sorted = new ArrayList<>(tasks);
        sorted.sort(Comparator.comparingInt(PersistentTask::getId));

        for (PersistentTask t : sorted) {
            if (t.getStatus() == Status.deleted) continue;
            total++;

            String marker = switch (t.getStatus()) {
                case pending -> "[ ]";
                case in_progress -> "[>]";
                case completed -> "[x]";
                case deleted -> "[-]";
            };

            sb.append(marker).append(" #").append(t.getId()).append(": ").append(t.getSubject());

            // Show blockedBy if pending
            if (t.getStatus() == Status.pending && !t.getBlockedBy().isEmpty()) {
                sb.append("  (blocked by: ").append(t.getBlockedBy()).append(")");
            }

            if (t.getActiveForm() != null && !t.getActiveForm().isBlank()) {
                sb.append(" (").append(t.getActiveForm()).append(")");
            }

            sb.append("\n");

            if (t.getStatus() == Status.completed) {
                completed++;
            }
        }

        sb.append("\n(").append(completed).append("/").append(total).append(" completed)");

        // Show available tasks (not blocked, not completed)
        List<PersistentTask> available = sorted.stream()
                .filter(t -> t.getStatus() == Status.pending && t.getBlockedBy().isEmpty())
                .toList();
        if (!available.isEmpty()) {
            sb.append("\nAvailable to start: ");
            sb.append(available.stream().map(t -> "#" + t.getId()).toList());
        }

        return sb.toString();
    }

    public String renderOne(int taskId) {
        PersistentTask t = cache.get(taskId);
        if (t == null) return "Task #" + taskId + " not found.";

        return String.format("""
                #%d: %s
                  Status: %s
                  Description: %s
                  Blocked by: %s
                  Owner: %s
                """,
                t.getId(), t.getSubject(), t.getStatus(),
                t.getDescription() != null ? t.getDescription() : "(none)",
                t.getBlockedBy().isEmpty() ? "none" : t.getBlockedBy(),
                t.getOwner().isEmpty() ? "(unassigned)" : t.getOwner());
    }
}
