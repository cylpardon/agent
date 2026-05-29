package com.core.agent.service;

import com.core.agent.config.AgentConfig;
import com.core.agent.model.Skill;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.stream.Stream;

/**
 * Registry of available skills. Scans the skills/ directory at startup
 * and provides two-layer access:
 * - metadata listing (name + description) for the system prompt
 * - full skill body via {@link #load(String)}
 */
@Component
public class SkillRegistry {

    private static final Logger log = LoggerFactory.getLogger(SkillRegistry.class);

    private final AgentConfig config;
    private final Map<String, Skill> skills = new LinkedHashMap<>();

    public SkillRegistry(AgentConfig config) {
        this.config = config;
    }

    @PostConstruct
    public void scan() {
        // 1. Try filesystem: {workspace}/skills/*.md
        Path skillsDir = Path.of(config.getWorkspace(), "skills");
        if (Files.isDirectory(skillsDir)) {
            try (Stream<Path> files = Files.list(skillsDir)) {
                files.filter(f -> f.toString().endsWith(".md"))
                        .forEach(this::loadFromFile);
            } catch (IOException e) {
                log.warn("Failed to scan skills directory: {}", e.getMessage());
            }
        }

        // 2. Fallback: classpath skills (auto-discover all skills/*.md)
        if (skills.isEmpty()) {
            String[] builtinSkills = {"math", "summarize", "travel"};
            for (String name : builtinSkills) {
                loadFromClasspath("skills/" + name + ".md");
            }
        }

        log.info("SkillRegistry loaded {} skills: {}", skills.size(),
                skills.keySet().stream().sorted().toList());
    }

    private void loadFromFile(Path file) {
        try {
            String content = Files.readString(file);
            String name = file.getFileName().toString().replace(".md", "");
            String[] parts = parseSkill(content);
            skills.put(name, new Skill(name, parts[0], parts[1]));
            log.info("  Loaded skill '{}' from {}", name, file);
        } catch (IOException e) {
            log.warn("Failed to load skill from {}: {}", file, e.getMessage());
        }
    }

    private void loadFromClasspath(String resourcePath) {
        try {
            var is = getClass().getClassLoader().getResourceAsStream(resourcePath);
            if (is != null) {
                String content = new String(is.readAllBytes());
                String name = resourcePath.replace("skills/", "").replace(".md", "");
                String[] parts = parseSkill(content);
                skills.put(name, new Skill(name, parts[0], parts[1]));
                log.info("  Loaded skill '{}' from classpath:{}", name, resourcePath);
            }
        } catch (IOException e) {
            log.debug("Skill not found on classpath: {}", resourcePath);
        }
    }

    /**
     * Parse a skill markdown file. First # heading → description, rest → body.
     */
    private String[] parseSkill(String content) {
        String description = "";
        String body = content;

        int headingEnd = content.indexOf('\n');
        if (headingEnd > 0 && content.startsWith("# ")) {
            description = content.substring(2, headingEnd).trim();
            body = content.substring(headingEnd + 1).stripLeading();
        }
        // Use first non-empty line as description if no heading found
        if (description.isEmpty()) {
            for (String line : content.split("\n")) {
                String trimmed = line.trim();
                if (!trimmed.isEmpty() && !trimmed.startsWith("#")) {
                    description = trimmed;
                    break;
                }
            }
        }
        return new String[]{description, body};
    }

    public String load(String name) {
        Skill skill = skills.get(name);
        if (skill == null) {
            return "Skill not found: " + name + ". Available: " + listNames();
        }
        return skill.getBody();
    }

    public String listMetadata() {
        if (skills.isEmpty()) {
            return "(no skills available)";
        }
        StringBuilder sb = new StringBuilder("Available skills (use load_skill to load full instructions):\n");
        for (Skill skill : skills.values()) {
            sb.append("- ").append(skill.getName())
                    .append(": ").append(skill.getDescription()).append("\n");
        }
        return sb.toString().trim();
    }

    public String listNames() {
        return String.join(", ", skills.keySet());
    }

    public Map<String, Skill> getSkills() {
        return skills;
    }

    public boolean isEmpty() {
        return skills.isEmpty();
    }
}
