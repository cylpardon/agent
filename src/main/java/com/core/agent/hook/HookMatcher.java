package com.core.agent.hook;

import java.util.regex.Pattern;

/**
 * Matches tool names for hook filtering. Supports exact match and regex.
 */
public class HookMatcher {
    private final String pattern;
    private final boolean isRegex;
    private final Pattern compiled;

    public HookMatcher(String pattern) {
        this.pattern = pattern;
        // If pattern contains regex metacharacters, treat as regex
        this.isRegex = pattern.contains(".*") || pattern.contains("^") || pattern.contains("$")
                || pattern.contains("|") || pattern.contains("[") || pattern.contains("(");
        this.compiled = isRegex ? Pattern.compile(pattern) : null;
    }

    public boolean matches(String toolName) {
        if (pattern.equals("*") || pattern.isEmpty()) return true;
        if (isRegex) return compiled.matcher(toolName).find();
        return pattern.equals(toolName);
    }

    public String getPattern() { return pattern; }

    @Override
    public String toString() { return pattern; }
}
