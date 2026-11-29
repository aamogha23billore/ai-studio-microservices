package com.ai.SpringAiDemo;

import java.util.List;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
public class GenAIImageController {
    private final ImageService imageService;
    private final ImageHistoryRepository history;

    public GenAIImageController(ImageService imageService, ImageHistoryRepository history) {
        this.imageService = imageService;
        this.history = history;
    }

    @PostMapping(value = "/generate-image", consumes = MediaType.APPLICATION_JSON_VALUE,
                 produces = MediaType.IMAGE_PNG_VALUE)
    public ResponseEntity<byte[]> generateImage(@AuthenticationPrincipal Jwt jwt, @RequestBody ImageRequest request) {
        byte[] image = imageService.generateImage(request.getPrompt());
        UUID id = history.save(jwt.getSubject(), request.getPrompt().strip(), image);
        return ResponseEntity.ok().contentType(MediaType.IMAGE_PNG)
                .cacheControl(CacheControl.noStore()).header("X-Image-Id", id.toString()).body(image);
    }

    @GetMapping("/api/images")
    public ResponseEntity<List<ImageHistoryRepository.ImageSummary>> list(
            @AuthenticationPrincipal Jwt jwt, @RequestParam(defaultValue = "0") int page) {
        if (page < 0 || page > 10000) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid page.");
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(history.list(jwt.getSubject(), page));
    }

    @GetMapping(value = "/api/images/{id}/content", produces = MediaType.IMAGE_PNG_VALUE)
    public ResponseEntity<byte[]> content(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        byte[] png = history.read(jwt.getSubject(), id);
        if (png == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Image not found.");
        return ResponseEntity.ok().contentType(MediaType.IMAGE_PNG)
                .cacheControl(CacheControl.noStore()).body(png);
    }

    @DeleteMapping("/api/images/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        if (!history.delete(jwt.getSubject(), id))
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Image not found.");
    }
}
