package com.ai.SpringAiDemo.rag;

import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class DocumentRepository {
    private final JdbcTemplate jdbc;
    public DocumentRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    public record DocumentSummary(UUID id, String filename, int pageCount, long chunkCount) {}

    @Transactional
    public DocumentSummary save(String owner, String filename,
            PdfExtractionService.ExtractedPdf pdf, List<String> vectors) {
        if (vectors.size() != pdf.chunks().size()) throw new IllegalArgumentException("Vector count mismatch.");
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO documents(id, owner_id, filename, page_count) VALUES (?, ?, ?, ?)",
                id, owner, filename, pdf.pageCount());
        jdbc.batchUpdate("INSERT INTO document_chunks(document_id, chunk_index, page_number, content, embedding) VALUES (?, ?, ?, ?, CAST(? AS vector))",
                pdf.chunks(), 32, (ps, chunk) -> {
                    ps.setObject(1, id);
                    ps.setInt(2, chunk.index());
                    ps.setInt(3, chunk.pageNumber());
                    ps.setString(4, chunk.content());
                    ps.setString(5, vectors.get(chunk.index()));
                });
        return new DocumentSummary(id, filename, pdf.pageCount(), vectors.size());
    }

    public List<DocumentSummary> list(String owner) {
        return jdbc.query("""
                SELECT d.id, d.filename, d.page_count, count(c.id) AS chunk_count
                FROM documents d LEFT JOIN document_chunks c ON c.document_id = d.id
                WHERE d.owner_id = ?
                GROUP BY d.id ORDER BY d.created_at DESC
                """, (rs, row) -> new DocumentSummary(rs.getObject("id", UUID.class),
                rs.getString("filename"), rs.getInt("page_count"), rs.getLong("chunk_count")), owner);
    }

    public boolean delete(String owner, UUID id) {
        return jdbc.update("DELETE FROM documents WHERE id = ? AND owner_id = ?", id, owner) == 1;
    }
}
