package com.core.agent.cli;

import com.core.agent.model.AgentResponse;
import com.core.agent.service.AgentLoopService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Scanner;

/**
 * Interactive REPL — matches the Python reference's __main__ block:
 *
 *   history = []
 *   while True:
 *       query = input("s01 >> ")
 *       if query in ("q", "exit", ""): break
 *       state = LoopState(messages=history)
 *       agent_loop(state)
 *       final_text = extract_text(history[-1]["content"])
 *       print(final_text)
 *
 * Enabled only when {@code agent.cli.enabled=true} or profile {@code cli}.
 */
@Component
@ConditionalOnProperty(name = "agent.cli.enabled", havingValue = "true")
public class AgentCli implements CommandLineRunner {

    private static final Logger log = LoggerFactory.getLogger(AgentCli.class);

    // ANSI colors matching Python reference
    private static final String CYAN  = "\033[36m";
    private static final String RESET = "\033[0m";

    private final AgentLoopService agentLoopService;

    public AgentCli(AgentLoopService agentLoopService) {
        this.agentLoopService = agentLoopService;
    }

    @Override
    public void run(String... args) {
        log.info("Agent CLI started. Type 'q' / 'exit' / empty line to quit.");

        List<String> history = new ArrayList<>();
        Scanner scanner = new Scanner(System.in);

        while (true) {
            // ── Read user input ──────────────────────────────────
            System.out.print(CYAN + "s01 >> " + RESET);
            String query;

            try {
                query = scanner.nextLine();
            } catch (Exception e) {
                break; // EOF / Ctrl+D
            }

            // ── Exit condition ───────────────────────────────────
            if (query == null || query.isBlank() || "q".equalsIgnoreCase(query.strip()) || "exit".equalsIgnoreCase(query.strip())) {
                System.out.println("Bye.");
                break;
            }

            // ── Run agent loop ───────────────────────────────────
            history.add(query);
            try {
                AgentResponse result = agentLoopService.run(query);

                // ── Print final text ─────────────────────────────
                if (result.getFinalText() != null && !result.getFinalText().isBlank()) {
                    System.out.println();
                    System.out.println(result.getFinalText());
                    System.out.println();
                }
            } catch (Exception e) {
                System.err.println("Error: " + e.getMessage());
            }
        }
    }
}
