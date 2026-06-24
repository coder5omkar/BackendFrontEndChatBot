package com.chatbot.service;

import com.chatbot.model.Document;
import com.chatbot.model.DocumentChunk;
import com.chatbot.repository.DocumentChunkRepository;
import com.chatbot.repository.DocumentRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.ByteBuffer;
import java.util.*;
import java.util.stream.Collectors;

@Service
public class RagService {

    private static final int CHUNK_SIZE = 500;
    private static final int CHUNK_OVERLAP = 100;
    private static final int TOP_K = 3;
    private static final String OLLAMA_EMBED_MODEL = "nomic-embed-text";
    private static final String OPENAI_EMBED_MODEL = "text-embedding-3-small";
    private static final String DEFAULT_OLLAMA_URL = "http://localhost:11434";

    private final ObjectMapper mapper = new ObjectMapper();
    private final DocumentRepository docRepo;
    private final DocumentChunkRepository chunkRepo;

    public RagService(DocumentRepository docRepo, DocumentChunkRepository chunkRepo) {
        this.docRepo = docRepo;
        this.chunkRepo = chunkRepo;
    }

    @Transactional
    public Document ingestDocument(String filename, String content, String ollamaUrl, String openaiKey) {
        var doc = docRepo.save(new Document(filename, content));
        var chunks = chunkText(content);
        boolean useOpenAI = openaiKey != null && !openaiKey.isBlank();
        String provider = useOpenAI ? "openai" : "ollama";
        String model = useOpenAI ? OPENAI_EMBED_MODEL : OLLAMA_EMBED_MODEL;

        for (int i = 0; i < chunks.size(); i++) {
            var embedding = serializeEmbedding(generateEmbedding(chunks.get(i), ollamaUrl, openaiKey));
            chunkRepo.save(new DocumentChunk(doc.getId(), i, chunks.get(i), embedding, provider, model));
        }

        return doc;
    }

    @Transactional
    public void deleteDocument(Long documentId) {
        chunkRepo.deleteByDocumentId(documentId);
        docRepo.deleteById(documentId);
    }

    public List<Document> listDocuments() {
        return docRepo.findAll();
    }

    public String retrieveContext(String query, String ollamaUrl, String openaiKey) {
        var allChunks = chunkRepo.findAll();

        if (allChunks.isEmpty()) return "";

        // Use the same embedding provider/model as the stored chunks
        var sample = allChunks.get(0);
        String embedProvider = sample.getEmbeddingProvider();
        String embedModel = sample.getEmbeddingModel();
        float[] queryEmbedding;

        if (embedProvider == null) {
            // legacy chunk without provider tracking — use current preference
            if (openaiKey != null && !openaiKey.isBlank()) {
                queryEmbedding = generateOpenAIEmbedding(query, openaiKey);
            } else {
                queryEmbedding = generateOllamaEmbedding(query, ollamaUrl);
            }
        } else if ("openai".equals(embedProvider)) {
            queryEmbedding = generateOpenAIEmbedding(query, openaiKey != null ? openaiKey : "");
        } else {
            queryEmbedding = generateOllamaEmbedding(query, ollamaUrl);
        }

        var scored = allChunks.stream()
                .map(chunk -> {
                    var emb = deserializeEmbedding(chunk.getEmbedding());
                    double similarity = cosineSimilarity(queryEmbedding, emb);
                    return new AbstractMap.SimpleEntry<>(chunk, similarity);
                })
                .sorted((a, b) -> Double.compare(b.getValue(), a.getValue()))
                .limit(TOP_K)
                .collect(Collectors.toList());

        return scored.stream()
                .map(e -> e.getKey().getContent())
                .collect(Collectors.joining("\n\n---\n\n"));
    }

    private List<String> chunkText(String text) {
        var chunks = new ArrayList<String>();
        var paragraphs = text.split("\\n\\s*\\n");
        var current = new StringBuilder();

        for (var para : paragraphs) {
            para = para.trim();
            if (para.isEmpty()) continue;

            if (para.length() > CHUNK_SIZE) {
                if (current.length() > 0) {
                    chunks.add(current.toString().trim());
                    current = new StringBuilder();
                }
                for (int i = 0; i < para.length(); i += CHUNK_SIZE - CHUNK_OVERLAP) {
                    int end = Math.min(i + CHUNK_SIZE, para.length());
                    String sub = para.substring(i, end).trim();
                    if (!sub.isEmpty()) chunks.add(sub);
                }
                continue;
            }

            if (current.length() + para.length() > CHUNK_SIZE && current.length() > 0) {
                chunks.add(current.toString().trim());
                String overlap = current.length() > CHUNK_OVERLAP
                        ? current.substring(current.length() - CHUNK_OVERLAP) : current.toString();
                current = new StringBuilder(overlap);
                if (!overlap.isEmpty() && !overlap.endsWith(" ")) current.append(" ");
                current.append(para);
            } else {
                if (current.length() > 0) current.append("\n\n");
                current.append(para);
            }
        }

        if (current.length() > 0) {
            chunks.add(current.toString().trim());
        }

        return chunks;
    }

    private float[] generateEmbedding(String text, String ollamaUrl, String openaiKey) {
        if (openaiKey != null && !openaiKey.isBlank()) {
            return generateOpenAIEmbedding(text, openaiKey);
        }
        return generateOllamaEmbedding(text, ollamaUrl);
    }

    private float[] generateOpenAIEmbedding(String text, String apiKey) {
        try {
            URL url = new URL("https://api.openai.com/v1/embeddings");
            HttpURLConnection conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("POST");
            conn.setRequestProperty("Authorization", "Bearer " + apiKey);
            conn.setRequestProperty("Content-Type", "application/json");
            conn.setDoOutput(true);

            mapper.writeValue(conn.getOutputStream(), Map.of(
                    "model", OPENAI_EMBED_MODEL,
                    "input", text
            ));

            JsonNode json = mapper.readTree(conn.getInputStream());
            var data = json.get("data");
            if (data != null && data.isArray() && data.size() > 0) {
                var embeddingArray = data.get(0).get("embedding");
                float[] embedding = new float[embeddingArray.size()];
                for (int i = 0; i < embeddingArray.size(); i++) {
                    embedding[i] = (float) embeddingArray.get(i).asDouble();
                }
                return embedding;
            }
            throw new RuntimeException("No embedding in response: " + json);
        } catch (Exception e) {
            throw new RuntimeException("OpenAI embedding failed: " + e.getMessage(), e);
        }
    }

    private float[] generateOllamaEmbedding(String text, String baseUrl) {
        try {
            var urlStr = (baseUrl != null && !baseUrl.isBlank() ? baseUrl : DEFAULT_OLLAMA_URL) + "/api/embeddings";
            URL url = new URL(urlStr);
            HttpURLConnection conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("POST");
            conn.setRequestProperty("Content-Type", "application/json");
            conn.setDoOutput(true);

            mapper.writeValue(conn.getOutputStream(), Map.of(
                    "model", OLLAMA_EMBED_MODEL,
                    "prompt", text
            ));

            int status = conn.getResponseCode();
            if (status != 200) {
                var errStream = conn.getErrorStream();
                String errorBody = errStream != null ? new String(errStream.readAllBytes()) : "no body";
                throw new RuntimeException("Ollama returned " + status + ": " + errorBody);
            }

            JsonNode json = mapper.readTree(conn.getInputStream());
            var embeddingArray = json.get("embedding");
            if (embeddingArray == null || !embeddingArray.isArray()) {
                throw new RuntimeException("No embedding in response: " + json);
            }

            float[] embedding = new float[embeddingArray.size()];
            for (int i = 0; i < embeddingArray.size(); i++) {
                embedding[i] = (float) embeddingArray.get(i).asDouble();
            }
            return embedding;
        } catch (Exception e) {
            throw new RuntimeException("Ollama embedding failed: " + e.getMessage(), e);
        }
    }

    private double cosineSimilarity(float[] a, float[] b) {
        double dot = 0, normA = 0, normB = 0;
        for (int i = 0; i < a.length; i++) {
            dot += a[i] * b[i];
            normA += a[i] * a[i];
            normB += b[i] * b[i];
        }
        return dot / (Math.sqrt(normA) * Math.sqrt(normB));
    }

    private byte[] serializeEmbedding(float[] embedding) {
        var buffer = ByteBuffer.allocate(embedding.length * 4);
        buffer.asFloatBuffer().put(embedding);
        return buffer.array();
    }

    private float[] deserializeEmbedding(byte[] bytes) {
        var embedding = new float[bytes.length / 4];
        ByteBuffer.wrap(bytes).asFloatBuffer().get(embedding);
        return embedding;
    }
}
