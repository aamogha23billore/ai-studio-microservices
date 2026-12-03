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

    public record Source(int pageNumber, int chunkIndex, String content, double similarity) {}

    public boolean exists(String owner, UUID id) {
        return Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM documents WHERE id = ? AND owner_id = ?)",
                Boolean.class, id, owner));
    }

    public List<Source> search(String owner, UUID id, String vector, String question) {
        return jdbc.query("""
                WITH scoped AS (
                    SELECT c.id, c.page_number, c.chunk_index, c.content,
                           1 - (c.embedding <=> CAST(? AS vector)) AS similarity,
                           to_tsvector('english', c.content) AS terms
                    FROM document_chunks c JOIN documents d ON d.id = c.document_id
                    WHERE d.id = ? AND d.owner_id = ?
                ), query AS (
                    SELECT to_tsquery('english', COALESCE(NULLIF(array_to_string(tsvector_to_array(to_tsvector('english', ?)), ' | '), ''), '')) AS terms
                ), semantic AS (
                    SELECT id, row_number() OVER (ORDER BY similarity DESC, chunk_index) AS rank
                    FROM scoped WHERE similarity >= 0.25
                    ORDER BY similarity DESC, chunk_index LIMIT 12
                ), lexical AS (
                    SELECT s.id, row_number() OVER (
                        ORDER BY ts_rank_cd(s.terms, q.terms) DESC, s.chunk_index
                    ) AS rank
                    FROM scoped s CROSS JOIN query q
                    WHERE s.terms @@ q.terms
                    ORDER BY ts_rank_cd(s.terms, q.terms) DESC, s.chunk_index LIMIT 12
                ), fused AS (
                    SELECT COALESCE(v.id, l.id) AS id,
                           COALESCE(1.0 / (60 + v.rank), 0) +
                           COALESCE(1.0 / (60 + l.rank), 0) AS score
                    FROM semantic v FULL OUTER JOIN lexical l ON l.id = v.id
                )
                SELECT s.page_number, s.chunk_index, s.content, s.similarity
                FROM fused f JOIN scoped s ON s.id = f.id
                ORDER BY f.score DESC, s.similarity DESC, s.chunk_index
                LIMIT 4
                """, (rs, row) -> new Source(rs.getInt("page_number"), rs.getInt("chunk_index"),
                        rs.getString("content"), rs.getDouble("similarity")), vector, id, owner, question);
    }

    public List<Source> smallDocumentContext(String owner, UUID id, String vector) {
        return jdbc.query("""
                SELECT c.page_number, c.chunk_index, c.content,
                       1 - (c.embedding <=> CAST(? AS vector)) AS similarity
                FROM document_chunks c JOIN documents d ON d.id = c.document_id
                WHERE d.id = ? AND d.owner_id = ?
                  AND (SELECT count(*) FROM document_chunks x WHERE x.document_id = d.id) <= 8
                ORDER BY c.chunk_index
                """, (rs, row) -> new Source(rs.getInt("page_number"), rs.getInt("chunk_index"),
                        rs.getString("content"), rs.getDouble("similarity")), vector, id, owner);
    }
}
