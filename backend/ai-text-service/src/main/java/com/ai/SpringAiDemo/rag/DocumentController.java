package com.ai.SpringAiDemo.rag;

import java.io.IOException;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.Semaphore;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/documents")
public class DocumentController {
    private final PdfExtractionService pdfs;
    private final LocalEmbeddingService embeddings;
    private final DocumentRepository documents;
    private final DocumentQuestionService questionService;
    private final DocumentHistoryRepository history;
    private final Semaphore ingestion = new Semaphore(1);

    public DocumentController(PdfExtractionService pdfs, LocalEmbeddingService embeddings,
                              DocumentRepository documents, DocumentQuestionService questionService,
                              DocumentHistoryRepository history) {
        this.pdfs = pdfs;
        this.embeddings = embeddings;
        this.documents = documents;
        this.questionService = questionService;
        this.history = history;
    }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public DocumentRepository.DocumentSummary upload(@AuthenticationPrincipal Jwt jwt,
                                                       @RequestParam("file") MultipartFile file) {
        if (!ingestion.tryAcquire()) {
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "Document processing busy.");
        }
        try {
            if (file.isEmpty() || file.getSize() > PdfExtractionService.MAX_BYTES) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "PDF must be between 1 byte and 10 MiB.");
            }
            String original = file.getOriginalFilename();
            String name = original == null ? "" : original.replace('\\', '/');
            name = name.substring(name.lastIndexOf('/') + 1).replaceAll("\\p{Cntrl}", "").strip();
            if (name.length() > 255 || !name.toLowerCase(Locale.ROOT).endsWith(".pdf")) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A PDF filename is required.");
            }
            PdfExtractionService.ExtractedPdf pdf;
            try {
                pdf = pdfs.extract(file.getBytes());
            } catch (IOException | IllegalArgumentException ex) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid, protected, empty or oversized PDF.");
            }
            List<String> vectors;
            try {
                vectors = embeddings.embed(pdf.chunks().stream().map(PdfExtractionService.Chunk::content).toList());
            } catch (IllegalStateException ex) {
                throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Local embedding provider unavailable.");
            }
            return documents.save(jwt.getSubject(), name, pdf, vectors);
        } finally {
            ingestion.release();
        }
    }

    @GetMapping
    public List<DocumentRepository.DocumentSummary> list(@AuthenticationPrincipal Jwt jwt) {
        return documents.list(jwt.getSubject());
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        if (!documents.delete(jwt.getSubject(), id)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Document not found.");
        }
    }

    public record QuestionRequest(String question) {}

    @PostMapping(value = "/{id}/ask", consumes = MediaType.APPLICATION_JSON_VALUE)
    public DocumentQuestionService.Answer ask(@AuthenticationPrincipal Jwt jwt,
            @PathVariable UUID id, @RequestBody QuestionRequest request) {
        var answer = questionService.ask(jwt.getSubject(), id, request.question());
        history.save(jwt.getSubject(), id, request.question().strip(), answer);
        return answer;
    }

    @GetMapping("/{id}/history")
    public List<DocumentHistoryRepository.Entry> history(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        if (!documents.exists(jwt.getSubject(), id)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Document not found.");
        }
        return history.list(jwt.getSubject(), id);
    }
}
