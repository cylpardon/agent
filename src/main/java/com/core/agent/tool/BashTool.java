package com.core.agent.tool;

import com.core.agent.model.ToolDefinition;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

@Component
public class BashTool implements Tool {

    @Override
    public String getName() {
        return "bash";
    }

    @Override
    public ToolDefinition getDefinition() {
        return new ToolDefinition(
                "bash",
                "Execute a bash command. Use this tool to run shell commands, list files, read file contents, etc.",
                Map.of(
                        "type", "object",
                        "properties", Map.of(
                                "command", Map.of(
                                        "type", "string",
                                        "description", "The bash command to execute"
                                )
                        ),
                        "required", List.of("command")
                )
        );
    }

    @Override
    public String execute(Map<String, Object> input) {
        String command = (String) input.get("command");
        if (command == null || command.isBlank()) {
            return "Error: command is required";
        }

        // Block dangerous commands (matching Python reference)
        String[] dangerous = {"rm -rf /", "sudo", "shutdown", "reboot", "> /dev/"};
        for (String item : dangerous) {
            if (command.contains(item)) {
                return "Error: Dangerous command blocked";
            }
        }

        try {
            ProcessBuilder pb = new ProcessBuilder("bash", "-c", command);
            pb.redirectErrorStream(true);
            Process process = pb.start();

            boolean finished = process.waitFor(120, TimeUnit.SECONDS);
            if (!finished) {
                process.destroyForcibly();
                return "Error: Timeout (120s)";
            }

            String output = new String(process.getInputStream().readAllBytes());
            if (output.isEmpty()) {
                return "(no output)";
            }
            // Truncate at 50000 chars (matching Python reference)
            output = output.stripTrailing();
            if (output.length() > 50000) {
                output = output.substring(0, 50000);
            }
            return output;
        } catch (IOException e) {
            return "Error: " + e.getMessage();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return "Error: Command was interrupted";
        }
    }
}
