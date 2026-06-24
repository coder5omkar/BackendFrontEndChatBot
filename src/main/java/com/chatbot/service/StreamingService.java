package com.chatbot.service;

import com.chatbot.model.ChatMessage;
import com.chatbot.model.ChatRequest;
import com.chatbot.model.ChatSession;
import com.chatbot.repository.MessageRepository;
import com.chatbot.repository.SessionRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.transaction.Transactional;
import org.springframework.stereotype.Service;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.stream.Collectors;

@Service
public class StreamingService {

    private final ObjectMapper mapper = new ObjectMapper();
    private final SessionRepository sessionRepo;
    private final MessageRepository messageRepo;

    public StreamingService(SessionRepository sessionRepo, MessageRepository messageRepo) {
        this.sessionRepo = sessionRepo;
        this.messageRepo = messageRepo;
    }

    @Transactional
    public ChatSession getOrCreateSession(Long sessionId, String provider, String model) {
        if (sessionId != null) {
            return sessionRepo.findById(sessionId)
                    .orElseGet(() -> sessionRepo.save(new ChatSession("Chat", provider, model)));
        }
        return sessionRepo.save(new ChatSession("Chat", provider, model));
    }

    public void stream(ChatRequest request, ChatSession session, Consumer<String> onToken, Consumer<String> onComplete, Consumer<Throwable> onError) {
        try {
            String content = switch (request.getProvider()) {
                case "openai" -> streamOpenAI(request, onToken);
                case "ollama" -> streamOllama(request, onToken);
                default -> throw new IllegalArgumentException("Unknown provider: " + request.getProvider());
            };
            onComplete.accept(content);
        } catch (Exception e) {
            onError.accept(e);
        }
    }

    @Transactional
    public void saveUserMessage(ChatSession session, String content) {
        messageRepo.save(new ChatMessage(session, "user", content));
        if (session.getMessages().isEmpty()) {
            String name = content.length() > 50 ? content.substring(0, 50) + "..." : content;
            session.setName(name);
            sessionRepo.save(session);
        }
    }

    @Transactional
    public void saveAssistantMessage(ChatSession session, String content) {
        messageRepo.save(new ChatMessage(session, "assistant", content));
    }

    private String streamOpenAI(ChatRequest request, Consumer<String> onToken) throws Exception {
        URL url = new URL("https://api.openai.com/v1/chat/completions");
        HttpURLConnection conn = (HttpURLConnection) url.openConnection();
        conn.setRequestMethod("POST");
        conn.setRequestProperty("Authorization", "Bearer " + request.getApiKey());
        conn.setRequestProperty("Content-Type", "application/json");
        conn.setDoOutput(true);

        var messages = request.getMessages().stream()
                .map(m -> Map.of("role", m.getRole(), "content", m.getContent()))
                .collect(Collectors.toList());

        mapper.writeValue(conn.getOutputStream(), Map.of(
                "model", request.getModel() != null ? request.getModel() : "gpt-4o-mini",
                "messages", messages,
                "stream", true
        ));

        StringBuilder full = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(conn.getInputStream()))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.startsWith("data: ")) {
                    String data = line.substring(6).trim();
                    if ("[DONE]".equals(data)) continue;
                    JsonNode json = mapper.readTree(data);
                    JsonNode delta = json.path("choices").get(0).path("delta").path("content");
                    if (!delta.isMissingNode()) {
                        String token = delta.asText();
                        full.append(token);
                        onToken.accept(token);
                    }
                }
            }
        }
        return full.toString();
    }

    private String streamOllama(ChatRequest request, Consumer<String> onToken) throws Exception {
        String baseUrl = request.getOllamaUrl() != null && !request.getOllamaUrl().isBlank()
                ? request.getOllamaUrl() : "http://localhost:11434";

        URL url = new URL(baseUrl + "/api/chat");
        HttpURLConnection conn = (HttpURLConnection) url.openConnection();
        conn.setRequestMethod("POST");
        conn.setRequestProperty("Content-Type", "application/json");
        conn.setDoOutput(true);

        var messages = request.getMessages().stream()
                .map(m -> Map.of("role", m.getRole(), "content", m.getContent()))
                .collect(Collectors.toList());

        mapper.writeValue(conn.getOutputStream(), Map.of(
                "model", request.getModel() != null && !request.getModel().isBlank() ? request.getModel() : "llama3.2:3b",
                "messages", messages,
                "stream", true
        ));

        StringBuilder full = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(conn.getInputStream()))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.isBlank()) continue;
                JsonNode json = mapper.readTree(line);
                String token = json.path("message").path("content").asText();
                if (!token.isEmpty()) {
                    full.append(token);
                    onToken.accept(token);
                }
            }
        }
        return full.toString();
    }
}
