package com.chatbot.service;

import com.chatbot.model.ChatRequest;
import com.chatbot.model.ChatResponse;
import org.springframework.stereotype.Service;
import org.springframework.web.reactive.function.client.WebClient;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Service
public class OpenAIService {

    public ChatResponse chat(ChatRequest request) {
        var client = WebClient.builder()
                .baseUrl("https://api.openai.com/v1")
                .defaultHeader("Authorization", "Bearer " + request.getApiKey())
                .build();

        var body = Map.of(
                "model", request.getModel() != null ? request.getModel() : "gpt-4o-mini",
                "messages", request.getMessages().stream()
                        .map(m -> Map.of("role", m.getRole(), "content", m.getContent()))
                        .collect(Collectors.toList())
        );

        var response = client.post()
                .uri("/chat/completions")
                .bodyValue(body)
                .retrieve()
                .bodyToMono(Map.class)
                .block();

        var choice = ((List<Map>) response.get("choices")).get(0);
        var message = (Map<String, String>) choice.get("message");
        var model = (String) response.get("model");

        return new ChatResponse(message.get("content"), model, "openai");
    }

    public List<String> listModels(String apiKey) {
        var client = WebClient.builder()
                .baseUrl("https://api.openai.com/v1")
                .defaultHeader("Authorization", "Bearer " + apiKey)
                .build();

        var response = client.get()
                .uri("/models")
                .retrieve()
                .bodyToMono(Map.class)
                .block();

        var data = (List<Map>) response.get("data");
        return data.stream()
                .map(m -> (String) m.get("id"))
                .filter(id -> id.startsWith("gpt"))
                .collect(Collectors.toList());
    }
}
