package com.chatbot.service;

import com.chatbot.model.ChatRequest;
import com.chatbot.model.ChatResponse;
import org.springframework.stereotype.Service;
import org.springframework.web.reactive.function.client.WebClient;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Service
public class OllamaService {

    private String defaultBaseUrl = "http://localhost:11434";

    public ChatResponse chat(ChatRequest request) {
        var baseUrl = request.getOllamaUrl() != null && !request.getOllamaUrl().isBlank()
                ? request.getOllamaUrl() : defaultBaseUrl;

        var client = WebClient.builder()
                .baseUrl(baseUrl)
                .build();

        var body = Map.of(
                "model", request.getModel() != null && !request.getModel().isBlank() ? request.getModel() : "llama3.2:3b",
                "messages", request.getMessages().stream()
                        .map(m -> Map.of("role", m.getRole(), "content", m.getContent()))
                        .collect(Collectors.toList()),
                "stream", false
        );

        var response = client.post()
                .uri("/api/chat")
                .bodyValue(body)
                .retrieve()
                .bodyToMono(Map.class)
                .block();

        var msgMap = (Map<String, String>) response.get("message");
        var content = msgMap != null ? msgMap.get("content") : "";
        var model = (String) response.get("model");

        return new ChatResponse(content, model, "ollama");
    }

    public List<String> listModels(String ollamaUrl) {
        var baseUrl = (ollamaUrl != null && !ollamaUrl.isBlank()) ? ollamaUrl : defaultBaseUrl;

        var client = WebClient.builder()
                .baseUrl(baseUrl)
                .build();

        var response = client.get()
                .uri("/api/tags")
                .retrieve()
                .bodyToMono(Map.class)
                .block();

        var models = (List<Map>) response.get("models");
        return models.stream()
                .map(m -> (String) m.get("name"))
                .collect(Collectors.toList());
    }
}
