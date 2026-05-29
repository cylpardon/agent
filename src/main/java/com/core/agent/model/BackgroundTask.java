package com.core.agent.model;

/**
 * A background task — runs a command in a daemon thread without blocking the agent loop.
 */
public class BackgroundTask {
    public enum Status { running, completed, failed, killed }

    private final String taskId;
    private final String command;
    private volatile Status status = Status.running;
    private volatile String result = "";
    private volatile Thread thread;

    public BackgroundTask(String taskId, String command) {
        this.taskId = taskId;
        this.command = command;
    }

    public String getTaskId() { return taskId; }
    public String getCommand() { return command; }
    public Status getStatus() { return status; }
    public void setStatus(Status status) { this.status = status; }
    public String getResult() { return result; }
    public void setResult(String result) { this.result = result; }
    public Thread getThread() { return thread; }
    public void setThread(Thread thread) { this.thread = thread; }
}
