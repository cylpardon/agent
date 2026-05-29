package com.core.agent.service;

import com.core.agent.model.BackgroundTask;
import com.core.agent.model.BackgroundTask.Status;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Manages background (async) command execution with a notification queue.
 * Matches Python S08: BackgroundManager with daemon threads + drain.
 */
@Component
public class BackgroundManager {

    private static final Logger log = LoggerFactory.getLogger(BackgroundManager.class);
    private static final int RESULT_MAX_CHARS = 500;

    private final Map<String, BackgroundTask> tasks = new ConcurrentHashMap<>();
    private final List<String> notificationQueue = Collections.synchronizedList(new ArrayList<>());
    private final AtomicInteger idCounter = new AtomicInteger(1);

    /**
     * Start a command in a background daemon thread. Returns immediately with task ID.
     */
    public String run(String command) {
        String taskId = "bg_" + idCounter.getAndIncrement();
        BackgroundTask task = new BackgroundTask(taskId, command);

        Thread thread = new Thread(() -> execute(task));
        thread.setDaemon(true);
        thread.setName("bg-" + taskId);
        task.setThread(thread);
        tasks.put(taskId, task);
        thread.start();

        log.info("Background task {} started: {}", taskId,
                command.length() > 80 ? command.substring(0, 80) + "..." : command);
        return taskId;
    }

    private void execute(BackgroundTask task) {
        try {
            ProcessBuilder pb = new ProcessBuilder("bash", "-c", task.getCommand());
            pb.redirectErrorStream(true);
            Process process = pb.start();

            boolean finished = process.waitFor(300, TimeUnit.SECONDS);
            if (!finished) {
                process.destroyForcibly();
                task.setResult("Error: Timeout (300s)");
                task.setStatus(Status.failed);
            } else {
                String output = new String(process.getInputStream().readAllBytes()).stripTrailing();
                task.setResult(output);
                task.setStatus(process.exitValue() == 0 ? Status.completed : Status.failed);
            }
        } catch (IOException e) {
            task.setResult("Error: " + e.getMessage());
            task.setStatus(Status.failed);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            task.setResult("Error: Interrupted");
            task.setStatus(Status.killed);
        }

        // Enqueue notification
        String notif = String.format("[Background task %s %s]\nCommand: %s\nResult: %s",
                task.getTaskId(), task.getStatus(),
                task.getCommand(),
                truncate(task.getResult(), RESULT_MAX_CHARS));
        notificationQueue.add(notif);
        log.info("Background task {} finished: {}", task.getTaskId(), task.getStatus());
    }

    /**
     * Drain all pending notifications. Called before each LLM call.
     */
    public List<String> drainNotifications() {
        List<String> pending = new ArrayList<>(notificationQueue);
        notificationQueue.clear();
        return pending;
    }

    public BackgroundTask getTask(String taskId) {
        return tasks.get(taskId);
    }

    public Collection<BackgroundTask> listTasks() {
        return new ArrayList<>(tasks.values());
    }

    public boolean kill(String taskId) {
        BackgroundTask task = tasks.get(taskId);
        if (task == null) return false;
        if (task.getStatus() != Status.running) return false;

        Thread thread = task.getThread();
        if (thread != null && thread.isAlive()) {
            thread.interrupt();
        }
        task.setStatus(Status.killed);
        task.setResult("Killed by user");
        return true;
    }

    public String renderStatus(String taskId) {
        BackgroundTask t = tasks.get(taskId);
        if (t == null) return "Task not found: " + taskId;
        String marker = switch (t.getStatus()) {
            case running -> "⏳";
            case completed -> "✅";
            case failed -> "❌";
            case killed -> "⛔";
        };
        return String.format("%s %s [%s] %s", marker, t.getTaskId(), t.getStatus(),
                t.getCommand().length() > 60 ? t.getCommand().substring(0, 60) + "..." : t.getCommand());
    }

    public String renderAll() {
        Collection<BackgroundTask> all = listTasks();
        if (all.isEmpty()) return "No background tasks.";

        StringBuilder sb = new StringBuilder("Background tasks:\n");
        for (BackgroundTask t : all) {
            sb.append(renderStatus(t.getTaskId())).append("\n");
        }
        return sb.toString().trim();
    }

    private String truncate(String s, int max) {
        if (s.length() <= max) return s;
        return s.substring(0, max) + "... [truncated, full result in background_status]";
    }
}
