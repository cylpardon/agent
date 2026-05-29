package com.core.agent.controller;

import com.core.agent.model.AgentRequest;
import com.core.agent.model.AgentResponse;
import com.core.agent.service.AgentLoopService;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/agent")
public class AgentController {

    private final AgentLoopService agentLoopService;

    public AgentController(AgentLoopService agentLoopService) {
        this.agentLoopService = agentLoopService;
    }

    @PostMapping("/chat")
    public AgentResponse chat(@RequestBody AgentRequest request) {
        return agentLoopService.run(request.getPrompt());
    }
}
