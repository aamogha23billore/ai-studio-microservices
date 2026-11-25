package com.ai.SpringAiDemo;

import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
public class GenAIImageController {

    private final ImageService imageService;

    public GenAIImageController(ImageService imageService) {
        this.imageService = imageService;
    }

    @PostMapping(
            value = "/generate-image",
            consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.IMAGE_PNG_VALUE
    )
    public ResponseEntity<byte[]> generateImage(
            @RequestBody ImageRequest request
    ) {

        byte[] image = imageService.generateImage(request.getPrompt());

        return ResponseEntity.ok()
                .contentType(MediaType.IMAGE_PNG)
                .body(image);
    }
}