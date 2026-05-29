package com.core.agent.service;

import com.core.agent.model.ChatRequest;
import com.core.agent.model.LLMResponse;
import com.core.agent.model.Message;
import com.core.agent.model.ToolDefinition;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestTemplate;

import java.util.List;

@Service
public class LLMClient {

    private static final Logger log = LoggerFactory.getLogger(LLMClient.class);

    private final RestTemplate restTemplate;
    private final String apiKey;
    private final String baseUrl;
    private final String model;

    public LLMClient(RestTemplate restTemplate,
                     @Value("${agent.llm.api-key}") String apiKey,
                     @Value("${agent.llm.base-url:https://api.anthropic.com}") String baseUrl,
                     @Value("${agent.llm.model:claude-sonnet-4-6}") String model) {
        this.restTemplate = restTemplate;
        this.apiKey = apiKey;
        this.baseUrl = baseUrl;
        this.model = model;
    }

    public LLMResponse chat(List<Message> messages, List<ToolDefinition> tools) {
        return chat(messages, tools, null, 4096);
    }

    public LLMResponse chat(List<Message> messages, List<ToolDefinition> tools, String systemPrompt) {
        return chat(messages, tools, systemPrompt, 4096);
    }

    public LLMResponse chat(List<Message> messages, List<ToolDefinition> tools, String systemPrompt, int maxTokens) {
        ChatRequest request = new ChatRequest();
        request.setModel(model);
        request.setMaxTokens(maxTokens);
        request.setMessages(messages);
        request.setTools(tools);
        if (systemPrompt != null && !systemPrompt.isBlank()) {
            request.setSystem(systemPrompt);
        }

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set("x-api-key", apiKey);
        headers.set("anthropic-version", "2023-06-01");

        HttpEntity<ChatRequest> entity = new HttpEntity<>(request, headers);

        try {
            return restTemplate.postForObject(baseUrl + "/v1/messages", entity, LLMResponse.class);
        } catch (HttpClientErrorException e) {
            log.warn("LLM API client error ({}): {}", e.getStatusCode(), e.getResponseBodyAsString());
            throw new RuntimeException("LLM API error: " + e.getMessage(), e);
        }
    }
}
