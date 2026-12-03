package com.ai.SpringAiDemo;

import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

@Repository
public class ImageJobRepository {
    private final JdbcTemplate jdbc;
    public ImageJobRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    public record Job(UUID id, String owner, String prompt, String status, String nativeJobId) {}

    @Transactional
    public ImageJobService.Status create(String owner, String prompt) {
        if (owner == null || owner.isBlank() || owner.length() > 255 ||
                prompt == null || prompt.isBlank() || prompt.length() > 4000)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid image job.");
        // Serialize admission across instances. Keep at most one outstanding local inference job.
        jdbc.query("SELECT pg_advisory_xact_lock(741826301)", rs -> { rs.next(); return null; });
        Long active = jdbc.queryForObject(
            "SELECT count(*) FROM image_jobs WHERE status IN ('queued','generating')", Long.class);
        if (active != null && active > 0)
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "Image generation already running.");
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO image_jobs(id, owner_id, prompt) VALUES (?, ?, ?)", id, owner, prompt.strip());
        jdbc.update("INSERT INTO image_job_outbox(job_id) VALUES (?)", id);
        return new ImageJobService.Status(id, "queued", "queued", null, null, null, null);
    }

    public record FailedJob(UUID id, String prompt, String error, int retryDepth) {}

    public List<FailedJob> retryable(String owner) {
        return jdbc.query("""
            SELECT j.id,j.prompt,j.error,j.retry_depth FROM image_jobs j
            WHERE j.owner_id=? AND j.status='failed' AND j.retry_depth<3
            AND NOT EXISTS (SELECT 1 FROM image_jobs child WHERE child.retry_of=j.id)
            ORDER BY j.created_at DESC LIMIT 20
            """,(rs,n)->new FailedJob(rs.getObject("id",UUID.class),rs.getString("prompt"),
                rs.getString("error"),rs.getInt("retry_depth")),owner);
    }

    @Transactional
    public ImageJobService.Status retry(String owner, UUID original) {
        jdbc.query("SELECT pg_advisory_xact_lock(741826301)", rs -> { rs.next(); return null; });
        var parent = jdbc.query("""
            SELECT id,prompt,error,retry_depth FROM image_jobs WHERE id=? AND owner_id=? AND status='failed'
            """,(rs,n)->new FailedJob(rs.getObject("id",UUID.class),rs.getString("prompt"),
                rs.getString("error"),rs.getInt("retry_depth")),original,owner);
        if (parent.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Failed job not found.");
        var existing = jdbc.query("SELECT id FROM image_jobs WHERE retry_of=? AND owner_id=?",
            (rs,n)->rs.getObject("id",UUID.class),original,owner);
        if (!existing.isEmpty()) return status(owner,existing.getFirst());
        var source=parent.getFirst();
        if (source.retryDepth()>=3) throw new ResponseStatusException(HttpStatus.CONFLICT,"Retry limit reached.");
        Long active=jdbc.queryForObject("SELECT count(*) FROM image_jobs WHERE status IN ('queued','generating')",Long.class);
        if (active!=null && active>0) throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS,"Image generation already running.");
        UUID id=UUID.randomUUID();
        jdbc.update("INSERT INTO image_jobs(id,owner_id,prompt,retry_of,retry_depth) VALUES (?,?,?,?,?)",
            id,owner,source.prompt(),original,source.retryDepth()+1);
        jdbc.update("INSERT INTO image_job_outbox(job_id) VALUES (?)",id);
        return status(owner,id);
    }

    public List<ImageJobService.Status> active(String owner) {
        return jdbc.query("""
            SELECT id,status,stage,completed_steps,total_steps,image_id,error
            FROM image_jobs WHERE owner_id=? AND status IN ('queued','generating')
            ORDER BY created_at DESC LIMIT 1
            """,(rs,n)->new ImageJobService.Status(
                rs.getObject("id",UUID.class),rs.getString("status"),rs.getString("stage"),
                rs.getObject("completed_steps",Integer.class),rs.getObject("total_steps",Integer.class),
                rs.getObject("image_id",UUID.class),rs.getString("error")),owner);
    }

    public ImageJobService.Status status(String owner, UUID id) {
        var rows = jdbc.query("""
            SELECT id,status,stage,completed_steps,total_steps,image_id,error
            FROM image_jobs WHERE id=? AND owner_id=?
            """, (rs,n) -> new ImageJobService.Status(
                rs.getObject("id",UUID.class),rs.getString("status"),rs.getString("stage"),
                rs.getObject("completed_steps",Integer.class),rs.getObject("total_steps",Integer.class),
                rs.getObject("image_id",UUID.class),rs.getString("error")), id, owner);
        if (rows.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Job not found.");
        return rows.getFirst();
    }

    public Job find(UUID id) {
        List<Job> rows = jdbc.query("""
            SELECT id,owner_id,prompt,status,native_job_id FROM image_jobs WHERE id=?
            """,(rs,n)->new Job(rs.getObject("id",UUID.class),rs.getString("owner_id"),
                rs.getString("prompt"),rs.getString("status"),rs.getString("native_job_id")),id);
        return rows.isEmpty()?null:rows.getFirst();
    }

    public void waitingForMemory(UUID id) {
        jdbc.update("UPDATE image_jobs SET stage='waiting_for_memory',updated_at=now() WHERE id=? AND status='queued'",id);
    }

    public boolean claim(UUID id) {
        return jdbc.update("""
            UPDATE image_jobs SET status='generating',stage='preparing',updated_at=now()
            WHERE id=? AND status='queued'
            """,id)==1;
    }

    public boolean attachNativeJob(UUID id,String nativeId) {
        return jdbc.update("""
            UPDATE image_jobs SET native_job_id=?,updated_at=now()
            WHERE id=? AND status='generating' AND native_job_id IS NULL
            """,nativeId,id)==1;
    }

    public void progress(UUID id,String stage,Integer completed,Integer total) {
        if (completed == null || total == null || total <= 0 || completed < 0 || completed > total) {
            completed=null; total=null;
        }
        if (stage == null || stage.isBlank() || stage.length()>64) stage="preparing";
        jdbc.update("""
            UPDATE image_jobs SET stage=?,completed_steps=?,total_steps=?,updated_at=now()
            WHERE id=? AND status='generating'
            """,stage,completed,total,id);
    }

    @Transactional
    public boolean complete(UUID id,byte[] png) {
        // The row lock and one transaction prevent duplicate gallery entries on redelivery.
        List<Job> rows=jdbc.query("""
            SELECT id,owner_id,prompt,status,native_job_id FROM image_jobs WHERE id=? FOR UPDATE
            """,(rs,n)->new Job(rs.getObject("id",UUID.class),rs.getString("owner_id"),
                rs.getString("prompt"),rs.getString("status"),rs.getString("native_job_id")),id);
        if (rows.isEmpty() || !"generating".equals(rows.getFirst().status())) return false;
        Job job=rows.getFirst();
        jdbc.update("INSERT INTO generated_images(id,owner_id,prompt,png) VALUES (?,?,?,?)",
            id,job.owner(),job.prompt(),png);
        jdbc.update("""
            UPDATE image_jobs SET status='completed',stage='completed',image_id=?,
            completed_steps=NULL,total_steps=NULL,error=NULL,updated_at=now() WHERE id=?
            """,id,id);
        return true;
    }

    public void fail(UUID id,String error) {
        jdbc.update("""
            UPDATE image_jobs SET status='failed',stage='failed',error=?,
            completed_steps=NULL,total_steps=NULL,updated_at=now()
            WHERE id=? AND status IN ('queued','generating')
            """,error,id);
    }
}
