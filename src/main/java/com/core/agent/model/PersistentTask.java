package com.core.agent.model;

import java.util.ArrayList;
import java.util.List;

/**
 * A persistent task stored as JSON in .tasks/ directory.
 * Tasks form a DAG via blockedBy/blocks dependency fields.
 * Survives context compression and session restarts.
 */
public class PersistentTask {
    public enum Status {
        pending, in_progress, completed, deleted
    }

    private int id;
    private String subject;
    private String description;
    private Status status = Status.pending;
    private List<Integer> blockedBy = new ArrayList<>();
    private String owner = "";
    private String activeForm = "";

    public PersistentTask() {
    }

    public PersistentTask(int id, String subject, String description) {
        this.id = id;
        this.subject = subject;
        this.description = description;
    }

    public int getId() { return id; }
    public void setId(int id) { this.id = id; }

    public String getSubject() { return subject; }
    public void setSubject(String subject) { this.subject = subject; }

    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }

    public Status getStatus() { return status; }
    public void setStatus(Status status) { this.status = status; }

    public List<Integer> getBlockedBy() { return blockedBy; }
    public void setBlockedBy(List<Integer> blockedBy) { this.blockedBy = blockedBy; }

    public String getOwner() { return owner; }
    public void setOwner(String owner) { this.owner = owner; }

    public String getActiveForm() { return activeForm; }
    public void setActiveForm(String activeForm) { this.activeForm = activeForm; }
}
