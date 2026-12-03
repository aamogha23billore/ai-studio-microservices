package com.ai.SpringAiDemo;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class ImageHistoryRepository {
    private final JdbcTemplate jdbc;
    public ImageHistoryRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    public record ImageSummary(UUID id, String prompt, String createdAt) {}

    public UUID save(String owner, String prompt, byte[] png) {
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO generated_images(id, owner_id, prompt, png) VALUES (?, ?, ?, ?)",
                id, owner, prompt, png);
        return id;
    }

    public List<ImageSummary> list(String owner, int page) {
        return jdbc.query("""
                SELECT id, prompt, created_at FROM generated_images
                WHERE owner_id = ? ORDER BY created_at DESC, id DESC LIMIT 12 OFFSET ?
                """, (rs, row) -> new ImageSummary(rs.getObject("id", UUID.class),
                rs.getString("prompt"), rs.getObject("created_at", OffsetDateTime.class).toInstant().toString()),
                owner, (long) page * 12);
    }

    public boolean exists(String owner, UUID id) {
        return Boolean.TRUE.equals(jdbc.queryForObject(
            "SELECT EXISTS(SELECT 1 FROM generated_images WHERE id=? AND owner_id=?)",Boolean.class,id,owner));
    }

    public byte[] read(String owner, UUID id) {
        return jdbc.query("SELECT png FROM generated_images WHERE id = ? AND owner_id = ?",
                rs -> rs.next() ? rs.getBytes("png") : null, id, owner);
    }

    public boolean delete(String owner, UUID id) {
        return jdbc.update("DELETE FROM generated_images WHERE id = ? AND owner_id = ?", id, owner) == 1;
    }
}
