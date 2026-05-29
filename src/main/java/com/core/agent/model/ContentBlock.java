package com.core.agent.model;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.LinkedHashMap;
import java.util.Map;

@JsonIgnoreProperties(ignoreUnknown = true)
public class ContentBlock {
    private String type;
    private String text;
    private String id;
    private String name;
    private Map<String, Object> input;
    private String thinking;
    private String signature;

    // Capture all unknown fields so we can pass them back to the API
    // (e.g., DeepSeek's "thinking" blocks need to round-trip)
    private Map<String, Object> extra = new LinkedHashMap<>();

    public ContentBlock() {
    }

    @JsonAnySetter
    public void setExtra(String key, Object value) {
        this.extra.put(key, value);
    }

    public Map<String, Object> getExtra() {
        return extra;
    }

    /**
     * Convert this block to a Map for serialization back to the LLM API.
     * Preserves ALL fields (known + extra) so model-specific block types survive round-tripping.
     */
    public Map<String, Object> toMap() {
        Map<String, Object> map = new LinkedHashMap<>(extra);
        map.put("type", type);
        if (text != null) map.put("text", text);
        if (id != null) map.put("id", id);
        if (name != null) map.put("name", name);
        if (input != null) map.put("input", input);
        if (thinking != null) map.put("thinking", thinking);
        if (signature != null) map.put("signature", signature);
        return map;
    }

    public String getType() {
        return type;
    }

    public void setType(String type) {
        this.type = type;
    }

    public String getText() {
        return text;
    }

    public void setText(String text) {
        this.text = text;
    }

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public Map<String, Object> getInput() {
        return input;
    }

    public void setInput(Map<String, Object> input) {
        this.input = input;
    }

    public String getThinking() {
        return thinking;
    }

    public void setThinking(String thinking) {
        this.thinking = thinking;
    }

    public String getSignature() {
        return signature;
    }

    public void setSignature(String signature) {
        this.signature = signature;
    }
}
