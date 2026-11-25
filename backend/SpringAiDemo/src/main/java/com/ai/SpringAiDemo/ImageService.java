package com.ai.SpringAiDemo;

import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.util.Map;

@Service
public class ImageService {

    private final RestClient restClient;

    private final String workerUrl =
            "https://cloudflare-image-worker.aamogha.workers.dev";

    public ImageService() {
        this.restClient = RestClient.create();
    }

    public byte[] generateImage(String prompt) {

        System.out.println("Sending prompt to Cloudflare Worker...");

        return restClient.post()
                .uri(workerUrl)
                .contentType(MediaType.APPLICATION_JSON)
                .accept(MediaType.IMAGE_PNG)
                .body(Map.of(
                        "prompt", prompt
                ))
                .retrieve()
                .body(byte[].class);
    }
}