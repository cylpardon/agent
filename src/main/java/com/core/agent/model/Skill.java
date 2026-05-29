package com.core.agent.model;

/**
 * A skill — domain knowledge loaded on-demand.
 * Matches Python S05: Skill(name, description, body).
 * <p>
 * Two-layer loading:
 * - Layer 1 (system prompt): name + description (~100 tokens)
 * - Layer 2 (load_skill tool): full body loaded on demand
 */
public class Skill {
    private String name;
    private String description;
    private String body;

    public Skill() {
    }

    public Skill(String name, String description, String body) {
        this.name = name;
        this.description = description;
        this.body = body;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public String getBody() {
        return body;
    }

    public void setBody(String body) {
        this.body = body;
    }
}
