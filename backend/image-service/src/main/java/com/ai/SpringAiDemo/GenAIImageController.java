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
    private final ImageHistoryRepository history;
    private final ImageJobService jobs;
    private final ImagePayloadCache cache;

    public GenAIImageController(ImageHistoryRepository history, ImageJobService jobs, ImagePayloadCache cache) {
        this.history = history;
        this.jobs = jobs;
        this.cache = cache;
    }

    @PostMapping(value = "/generate-image", consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.ACCEPTED)
    public ImageJobService.Status generateImage(@AuthenticationPrincipal Jwt jwt, @RequestBody ImageRequest request) {
        return jobs.submit(jwt.getSubject(), request.getPrompt());
    }

    @GetMapping("/api/images/jobs/active")
    public ResponseEntity<List<ImageJobService.Status>> active(@AuthenticationPrincipal Jwt jwt) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(jobs.active(jwt.getSubject()));
    }

    @GetMapping("/api/images/jobs/retryable")
    public ResponseEntity<List<ImageJobRepository.FailedJob>> retryable(@AuthenticationPrincipal Jwt jwt) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(jobs.retryable(jwt.getSubject()));
    }

    @PostMapping("/api/images/jobs/{id}/retry")
    public ResponseEntity<ImageJobService.Status> retry(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        return ResponseEntity.accepted().cacheControl(CacheControl.noStore()).body(jobs.retry(jwt.getSubject(),id));
    }

    @GetMapping("/api/images/jobs/{id}")
    public ResponseEntity<ImageJobService.Status> job(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(jobs.status(jwt.getSubject(), id));
    }

    @GetMapping("/api/images")
    public ResponseEntity<List<ImageHistoryRepository.ImageSummary>> list(
            @AuthenticationPrincipal Jwt jwt, @RequestParam(defaultValue = "0") int page) {
        if (page < 0 || page > 10000) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid page.");
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(history.list(jwt.getSubject(), page));
    }

    @GetMapping(value = "/api/images/{id}/content", produces = MediaType.IMAGE_PNG_VALUE)
    public ResponseEntity<byte[]> content(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        byte[] png = cache.read(jwt.getSubject(), id);
        if (png == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Image not found.");
        return ResponseEntity.ok().contentType(MediaType.IMAGE_PNG)
                .cacheControl(CacheControl.noStore()).body(png);
    }

    @DeleteMapping("/api/images/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        if (!cache.delete(jwt.getSubject(), id))
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Image not found.");
    }
}
