package com.ai.SpringAiDemo.rag;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

@Service
public class LocalEmbeddingService {
    private static final int DIMENSIONS = 384;
    private static final int BATCH_SIZE = 16;
    private final RestClient client;

    public LocalEmbeddingService(
            @Value("${spring.ai.ollama.base-url:http://localhost:11434}") String baseUrl) {
        var factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(5));
        factory.setReadTimeout(Duration.ofSeconds(90));
        this.client = RestClient.builder().baseUrl(baseUrl).requestFactory(factory).build();
    }

    public record EmbeddingResponse(List<List<Double>> embeddings) {}

    public List<String> embed(List<String> texts) {
        if (texts == null || texts.isEmpty() || texts.size() > 600 ||
                texts.stream().anyMatch(t -> t == null || t.isBlank() || t.length() > 2000)) {
            throw new IllegalArgumentException("Invalid embedding input.");
        }
        List<String> vectors = new ArrayList<>(texts.size());
        for (int start = 0; start < texts.size(); start += BATCH_SIZE) {
            List<String> batch = texts.subList(start, Math.min(start + BATCH_SIZE, texts.size()));
            EmbeddingResponse response;
            try {
                response = client.post().uri("/api/embed")
                        .body(Map.of("model", "all-minilm", "input", batch,
                                "keep_alive", 0, "truncate", false))
                        .retrieve().body(EmbeddingResponse.class);
            } catch (RestClientException ex) {
                throw new IllegalStateException("Local embedding provider unavailable or rejected input.", ex);
            }
            if (response == null || response.embeddings() == null ||
                    response.embeddings().size() != batch.size()) {
                throw new IllegalStateException("Unexpected embedding count.");
            }
            for (List<Double> vector : response.embeddings()) {
                if (vector == null || vector.size() != DIMENSIONS ||
                        vector.stream().anyMatch(v -> v == null || !Double.isFinite(v))) {
                    throw new IllegalStateException("Invalid embedding vector.");
                }
                if (vector.stream().allMatch(v -> v == 0.0)) {
                    throw new IllegalStateException("Zero embedding vector.");
                }
                vectors.add(vector.toString());
            }
        }
        return List.copyOf(vectors);
    }
}
