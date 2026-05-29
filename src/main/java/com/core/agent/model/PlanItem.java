package com.core.agent.model;

/**
 * A single plan item — matching Python's PlanItem dataclass.
 * <pre>
 * PlanItem:
 *   content:     str              # what to do
 *   status:      str = "pending"  # pending | in_progress | completed
 *   active_form: str = ""         # present-continuous label (friendly display)
 * </pre>
 */
public class PlanItem {
    public enum Status {
        pending, in_progress, completed
    }

    private String id;
    private String content;
    private Status status;
    private String activeForm;

    public PlanItem() {
    }

    public PlanItem(String id, String content, Status status, String activeForm) {
        this.id = id;
        this.content = content;
        this.status = status;
        this.activeForm = activeForm;
    }

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public String getContent() {
        return content;
    }

    public void setContent(String content) {
        this.content = content;
    }

    public Status getStatus() {
        return status;
    }

    public void setStatus(Status status) {
        this.status = status;
    }

    public String getActiveForm() {
        return activeForm;
    }

    public void setActiveForm(String activeForm) {
        this.activeForm = activeForm;
    }
}
