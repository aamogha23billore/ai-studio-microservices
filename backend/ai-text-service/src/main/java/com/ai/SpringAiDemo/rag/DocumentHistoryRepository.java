package com.ai.SpringAiDemo.rag;

import java.sql.Array;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class DocumentHistoryRepository {
    private final JdbcTemplate jdbc;
    public DocumentHistoryRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    public record Entry(long id, String question, String answer, String createdAt,
                        List<DocumentRepository.Source> sources) {}
    private record Stored(long id, String question, String answer, String createdAt,
                          Integer[] chunks, Double[] scores) {}

    @Transactional
    public void save(String owner, UUID document, String question, DocumentQuestionService.Answer answer) {
        Integer[] chunks = answer.sources().stream().map(DocumentRepository.Source::chunkIndex).toArray(Integer[]::new);
        Double[] scores = answer.sources().stream().map(DocumentRepository.Source::similarity).toArray(Double[]::new);
        int inserted = jdbc.update(connection -> {
            var ps = connection.prepareStatement("""
                    INSERT INTO document_answers(document_id, question, answer, source_chunks, source_scores)
                    SELECT id, ?, ?, ?, ? FROM documents WHERE id = ? AND owner_id = ?
                    """);
            ps.setString(1, question);
            ps.setString(2, answer.answer());
            ps.setArray(3, connection.createArrayOf("integer", chunks));
            ps.setArray(4, connection.createArrayOf("float8", scores));
            ps.setObject(5, document);
            ps.setString(6, owner);
            return ps;
        });
        if (inserted != 1) throw new org.springframework.web.server.ResponseStatusException(
                org.springframework.http.HttpStatus.NOT_FOUND, "Document not found.");
        // Bound retained history per document to control storage growth.
        jdbc.update("""
                DELETE FROM document_answers WHERE document_id = ?
                AND id IN (SELECT id FROM document_answers WHERE document_id = ?
                           ORDER BY id DESC OFFSET 100)
                """, document, document);
    }

    @Transactional(readOnly = true)
    public List<Entry> list(String owner, UUID document) {
        var stored = jdbc.query("""
                SELECT a.id, a.question, a.answer, a.created_at, a.source_chunks, a.source_scores
                FROM document_answers a JOIN documents d ON d.id = a.document_id
                WHERE d.id = ? AND d.owner_id = ? ORDER BY a.id DESC LIMIT 20
                """, (rs, row) -> {
            Array chunks = rs.getArray("source_chunks");
            Array scores = rs.getArray("source_scores");
            try {
                return new Stored(rs.getLong("id"), rs.getString("question"), rs.getString("answer"),
                        rs.getObject("created_at", java.time.OffsetDateTime.class).toInstant().toString(), (Integer[]) chunks.getArray(), (Double[]) scores.getArray());
            } finally {
                chunks.free();
                scores.free();
            }
        }, document, owner);
        List<Entry> entries = new ArrayList<>();
        for (Stored row : stored) {
            List<DocumentRepository.Source> sources = new ArrayList<>();
            for (int i = 0; i < row.chunks().length; i++) {
                double score = row.scores()[i];
                sources.addAll(jdbc.query("""
                        SELECT c.page_number, c.chunk_index, c.content
                        FROM document_chunks c JOIN documents d ON d.id = c.document_id
                        WHERE d.id = ? AND d.owner_id = ? AND c.chunk_index = ?
                        """, (rs, n) -> new DocumentRepository.Source(rs.getInt("page_number"),
                        rs.getInt("chunk_index"), rs.getString("content"), score),
                        document, owner, row.chunks()[i]));
            }
            entries.add(new Entry(row.id(), row.question(), row.answer(), row.createdAt(), List.copyOf(sources)));
        }
        return List.copyOf(entries);
    }
}
