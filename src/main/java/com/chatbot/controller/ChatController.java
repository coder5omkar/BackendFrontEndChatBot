package com.chatbot.controller;

import com.chatbot.model.*;
import com.chatbot.repository.MessageRepository;
import com.chatbot.repository.SessionRepository;
import com.chatbot.service.OllamaService;
import com.chatbot.service.OpenAIService;
import com.chatbot.service.RagService;
import com.chatbot.service.StreamingService;
import com.chatbot.service.TextExtractor;
import org.springframework.http.MediaType;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api")
public class ChatController {

    private final OpenAIService openAIService;
    private final OllamaService ollamaService;
    private final StreamingService streamingService;
    private final RagService ragService;
    private final TextExtractor textExtractor;
    private final SessionRepository sessionRepo;
    private final MessageRepository messageRepo;

    public ChatController(OpenAIService openAIService, OllamaService ollamaService,
                          StreamingService streamingService, RagService ragService,
                          TextExtractor textExtractor,
                          SessionRepository sessionRepo, MessageRepository messageRepo) {
        this.openAIService = openAIService;
        this.ollamaService = ollamaService;
        this.streamingService = streamingService;
        this.ragService = ragService;
        this.textExtractor = textExtractor;
        this.sessionRepo = sessionRepo;
        this.messageRepo = messageRepo;
    }

    @PostMapping("/chat")
    public ChatResponse chat(@RequestBody ChatRequest request) {
        return switch (request.getProvider()) {
            case "ollama" -> ollamaService.chat(request);
            case "openai" -> openAIService.chat(request);
            default -> throw new IllegalArgumentException("Unknown provider: " + request.getProvider());
        };
    }

    @PostMapping(value = "/chat/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter streamChat(@RequestBody ChatRequest request) {
        var session = streamingService.getOrCreateSession(
                request.getSessionId(), request.getProvider(), request.getModel());

        var lastMsg = request.getMessages() != null && !request.getMessages().isEmpty()
                ? request.getMessages().get(request.getMessages().size() - 1) : null;

        if (lastMsg != null && "user".equals(lastMsg.getRole())) {
            streamingService.saveUserMessage(session, lastMsg.getContent());
        }

        int ragChunks = 0;
        if (request.isUseRag() && lastMsg != null && "user".equals(lastMsg.getRole())) {
            String context = ragService.retrieveContext(lastMsg.getContent(), request.getOllamaUrl(), request.getApiKey());
            if (!context.isBlank()) {
                ragChunks = context.split("\\n---\\n").length + 1;
                lastMsg.setContent("Use the following context to answer.\n\nContext:\n---\n" + context + "\n---\n\nQuestion: " + lastMsg.getContent());
            }
        }
        final int ragChunksFinal = ragChunks;

        var emitter = new SseEmitter(300000L);

        emitter.onCompletion(() -> {});
        emitter.onTimeout(emitter::complete);

        Executors.newSingleThreadExecutor().submit(() -> {
            try {
                emitter.send(SseEmitter.event().name("session").data(new SessionDTO(session, session.getMessages().size())));

                if (ragChunksFinal > 0) {
                    emitter.send(SseEmitter.event().name("rag").data(java.util.Map.of("chunks", ragChunksFinal)));
                }

                streamingService.stream(request, session,
                        token -> {
                            try {
                                emitter.send(SseEmitter.event().name("token").data(java.util.Map.of("t", token)));
                            } catch (Exception e) {
                                throw new RuntimeException(e);
                            }
                        },
                        fullResponse -> {
                            try {
                                streamingService.saveAssistantMessage(session, fullResponse);
                                emitter.send(SseEmitter.event().name("done").data(""));
                                emitter.complete();
                            } catch (Exception e) {
                                // ignore
                            }
                        },
                        error -> {
                            try {
                                emitter.send(SseEmitter.event().name("error").data(error.getMessage()));
                                emitter.complete();
                            } catch (Exception e) {
                                // ignore
                            }
                        }
                );
            } catch (Exception e) {
                try {
                    emitter.send(SseEmitter.event().name("error").data(e.getMessage()));
                    emitter.complete();
                } catch (Exception ex) {
                    // ignore
                }
            }
        });

        return emitter;
    }

    @GetMapping("/models")
    public List<ModelInfo> getModels(
            @RequestParam(required = false) String openaiKey,
            @RequestParam(required = false) String ollamaUrl) {

        var openaiModels = openaiKey != null && !openaiKey.isBlank()
                ? openAIService.listModels(openaiKey) : List.<String>of();
        var ollamaModels = ollamaService.listModels(ollamaUrl);

        return List.of(
                new ModelInfo("openai", openaiModels),
                new ModelInfo("ollama", ollamaModels)
        );
    }

    @GetMapping("/sessions")
    @Transactional(readOnly = true)
    public List<SessionDTO> listSessions() {
        return sessionRepo.findAllByOrderByCreatedAtDesc().stream()
                .map(s -> new SessionDTO(s, s.getMessages().size()))
                .collect(Collectors.toList());
    }

    @GetMapping("/sessions/{id}/messages")
    public List<ChatMessage> getSessionMessages(@PathVariable Long id) {
        return messageRepo.findBySessionIdOrderByCreatedAtAsc(id);
    }

    @DeleteMapping("/sessions/{id}")
    public void deleteSession(@PathVariable Long id) {
        sessionRepo.deleteById(id);
    }

    @PostMapping("/documents/upload")
    public Document uploadDocument(@RequestParam("file") MultipartFile file,
                                    @RequestParam(required = false) String ollamaUrl,
                                    @RequestParam(required = false) String openaiKey) throws IOException {
        String content = textExtractor.extractText(file);
        return ragService.ingestDocument(file.getOriginalFilename(), content, ollamaUrl, openaiKey);
    }

    @GetMapping("/documents")
    public List<Document> listDocuments() {
        return ragService.listDocuments();
    }

    @DeleteMapping("/documents/{id}")
    public void deleteDocument(@PathVariable Long id) {
        ragService.deleteDocument(id);
    }
}
