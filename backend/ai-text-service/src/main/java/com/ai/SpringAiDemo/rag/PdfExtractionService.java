package com.ai.SpringAiDemo.rag;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.springframework.stereotype.Service;

@Service
public class PdfExtractionService {
    public static final int MAX_BYTES = 10 * 1024 * 1024;
    private static final int MAX_PAGES = 100;
    private static final int MAX_CHUNKS = 600;
    private static final int CHUNK_SIZE = 600;
    private static final int OVERLAP = 100;

    public record Chunk(int index, int pageNumber, String content) {}
    public record ExtractedPdf(int pageCount, List<Chunk> chunks) {}

    public ExtractedPdf extract(byte[] bytes) throws IOException {
        if (bytes == null || bytes.length == 0 || bytes.length > MAX_BYTES) {
            throw new IllegalArgumentException("PDF must be between 1 byte and 10 MiB.");
        }
        try (PDDocument document = Loader.loadPDF(bytes)) {
            if (document.isEncrypted() || !document.getCurrentAccessPermission().canExtractContent()) {
                throw new IllegalArgumentException("Protected PDFs are not supported.");
            }
            int pages = document.getNumberOfPages();
            if (pages < 1 || pages > MAX_PAGES) {
                throw new IllegalArgumentException("PDF must contain 1 to 100 pages.");
            }
            PDFTextStripper stripper = new PDFTextStripper();
            stripper.setSortByPosition(true);
            List<Chunk> chunks = new ArrayList<>();
            for (int page = 1; page <= pages; page++) {
                stripper.setStartPage(page);
                stripper.setEndPage(page);
                String text = stripper.getText(document).replace("\u0000", "").replaceAll("\\s+", " ").strip();
                appendChunks(text, page, chunks);
            }
            if (chunks.isEmpty()) {
                throw new IllegalArgumentException("No extractable text found; scanned PDFs require OCR.");
            }
            return new ExtractedPdf(pages, List.copyOf(chunks));
        }
    }

    private static void appendChunks(String text, int page, List<Chunk> chunks) {
        int start = 0;
        while (start < text.length()) {
            int end = Math.min(start + CHUNK_SIZE, text.length());
            if (end < text.length()) {
                int boundary = text.lastIndexOf(' ', end);
                if (boundary > start + CHUNK_SIZE / 2) end = boundary;
                if (Character.isHighSurrogate(text.charAt(end - 1))) end--;
            }
            String content = text.substring(start, end).strip();
            if (!content.isEmpty()) {
                if (chunks.size() >= MAX_CHUNKS) {
                    throw new IllegalArgumentException("PDF exceeds the 600-chunk processing limit.");
                }
                chunks.add(new Chunk(chunks.size(), page, content));
            }
            if (end == text.length()) break;
            start = end - OVERLAP;
            if (Character.isLowSurrogate(text.charAt(start))) start++;
        }
    }
}
