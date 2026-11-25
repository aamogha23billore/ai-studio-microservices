package com.ai.SpringAiDemo;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.server.ResponseStatusException;
import java.util.Map;

@Service
public class ImageService {
    private final RestClient client;
    private final String workerUrl;
    public ImageService(@Value("${ai.image.worker-url:}") String workerUrl) {
        this.workerUrl = workerUrl;
        var factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(5000);
        factory.setReadTimeout(60000);
        this.client = RestClient.builder().requestFactory(factory).build();
    }
    public byte[] generateImage(String prompt) {
        if (prompt == null || prompt.isBlank() || prompt.length() > 4000) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Prompt must contain 1 to 4000 characters");
        }
        if (workerUrl.isBlank()) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Image provider disabled");
        }
        return client.post().uri(workerUrl).contentType(MediaType.APPLICATION_JSON)
                .accept(MediaType.IMAGE_PNG).body(Map.of("prompt", prompt))
                .retrieve().body(byte[].class);
    }
}
