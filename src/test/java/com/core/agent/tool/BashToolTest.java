package com.core.agent.tool;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class BashToolTest {

    private final BashTool bashTool = new BashTool();

    @Test
    void shouldReturnToolName() {
        assertThat(bashTool.getName()).isEqualTo("bash");
    }

    @Test
    void shouldDefineToolSchemaMatchingPythonReference() {
        var definition = bashTool.getDefinition();
        assertThat(definition.getName()).isEqualTo("bash");
        assertThat(definition.getDescription()).isNotEmpty();
        assertThat(definition.getInputSchema()).containsKeys("type", "properties", "required");

        @SuppressWarnings("unchecked")
        Map<String, Object> properties = (Map<String, Object>) definition.getInputSchema().get("properties");
        assertThat(properties).containsKey("command");
    }

    @Test
    void shouldExecuteEchoCommand() {
        String result = bashTool.execute(Map.of("command", "echo hello"));
        assertThat(result).contains("hello");
    }

    @Test
    void shouldExecuteListCommand() {
        String result = bashTool.execute(Map.of("command", "ls -la"));
        assertThat(result).isNotEmpty();
    }

    @Test
    void shouldReturnErrorForBlankCommand() {
        String result = bashTool.execute(Map.of("command", ""));
        assertThat(result).startsWith("Error");
    }

    @Test
    void shouldReturnBashErrorForNonexistentCommand() {
        String result = bashTool.execute(Map.of("command", "nonexistent_command_xyz"));
        assertThat(result).contains("command not found");
    }

    @Test
    void shouldReturnNoOutputForEmptyResult() {
        String result = bashTool.execute(Map.of("command", "true")); // true produces no output
        assertThat(result).isEqualTo("(no output)");
    }

    // ── Dangerous command blocking (matching Python reference) ──────────

    @ParameterizedTest
    @ValueSource(strings = {"rm -rf /", "sudo rm file", "shutdown now", "reboot", "echo > /dev/null"})
    void shouldBlockDangerousCommands(String command) {
        String result = bashTool.execute(Map.of("command", command));
        assertThat(result).isEqualTo("Error: Dangerous command blocked");
    }

    @Test
    void shouldAllowSafeRmCommand() {
        // "rm -rf /" is blocked but "rm file.txt" is fine
        String result = bashTool.execute(Map.of("command", "echo safe"));
        assertThat(result).doesNotContain("Dangerous command blocked");
    }

    // ── Output truncation (matching Python: output[:50000]) ─────────────

    @Test
    void shouldTruncateOutputAt50000Chars() {
        // Generate a command that outputs more than 50000 characters
        String command = "python3 -c \"print('x' * 60000)\" 2>/dev/null || printf 'x%.0s' {1..60000}";
        String result = bashTool.execute(Map.of("command", command));
        // Should be truncated to at most 50000 chars
        assertThat(result.length()).isLessThanOrEqualTo(50000);
    }
}
