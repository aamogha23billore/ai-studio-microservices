package com.ai.SpringAiDemo;

import java.util.Base64;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import jakarta.annotation.PreDestroy;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.server.ResponseStatusException;

@Service
public class ImageJobService {
    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(ImageJobService.class);
    private final RestClient client;
    private final ImageHistoryRepository history;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Semaphore slot = new Semaphore(1);
    private final Map<UUID, Job> jobs = new ConcurrentHashMap<>();
    public record Status(UUID id, String status, String stage, Integer completed, Integer total, UUID imageId, String error) {}
    private static final class Job {
        final String owner;
        final long created = System.currentTimeMillis();
        volatile Status state;
        Job(String owner, UUID id) { this.owner = owner; this.state = new Status(id,"queued","queued",null,null,null,null); }
    }
    public record Submission(String id) {}
    public record Progress(String stage, Integer completed, Integer total, String unit) {}
    public record NativeImage(String b64_json) {}
    public record Result(java.util.List<NativeImage> images) {}
    public record NativeStatus(String status, Progress progress, Result result) {}
    public ImageJobService(ImageHistoryRepository history) {
        this.history = history;
        var factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(5000);
        factory.setReadTimeout(15000);
        client = RestClient.builder().baseUrl("http://127.0.0.1:7860").requestFactory(factory).build();
    }
    public Status submit(String owner, String prompt) {
        if (prompt == null || prompt.isBlank() || prompt.length()>4000)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Invalid prompt.");
        if (!slot.tryAcquire()) throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS,"Image generation already running.");
        jobs.entrySet().removeIf(e -> System.currentTimeMillis()-e.getValue().created>3600000);
        UUID id = UUID.randomUUID();
        Job job = new Job(owner,id);
        jobs.put(id,job);
        try {
            worker.execute(() -> run(job,id,prompt.strip()));
        } catch (RuntimeException ex) {
            jobs.remove(id); slot.release(); throw ex;
        }
        return job.state;
    }
    public Status status(String owner, UUID id) {
        Job job = jobs.get(id);
        if (job == null || !job.owner.equals(owner)) throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Job not found.");
        return job.state;
    }
    private void run(Job job, UUID id, String prompt) {
        String nativeId = null;
        boolean terminal = false;
        try {
            var submission = client.post().uri("/sdcpp/v1/img_gen").contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("prompt",prompt,"width",512,"height",512,"batch_count",1,"seed",-1,"preview","none","output_format","png",
                    "sample_params",Map.of("sample_method","euler_a","sample_steps",20)))
                .retrieve().body(Submission.class);
            if (submission == null || submission.id()==null || !submission.id().matches("[A-Za-z0-9_-]{1,128}"))
                throw new IllegalStateException("Invalid job response.");
            nativeId = submission.id();
            long deadline = System.nanoTime()+TimeUnit.MINUTES.toNanos(15);
            while (System.nanoTime()<deadline) {
                var response = client.get().uri("/sdcpp/v1/jobs/{id}",nativeId).retrieve().body(NativeStatus.class);
                if (response == null || response.status()==null) throw new IllegalStateException("Missing job status.");
                if ("completed".equals(response.status())) {
                    terminal = true;
                    job.state = new Status(id,"generating","saving",null,null,null,null);
                    if (response.result()==null || response.result().images()==null || response.result().images().size()!=1)
                        throw new IllegalStateException("Missing image.");
                    byte[] png = Base64.getDecoder().decode(response.result().images().getFirst().b64_json());
                    byte[] sig = {(byte)137,80,78,71,13,10,26,10};
                    if (png.length<8 || png.length>2097152 || !java.util.Arrays.equals(sig,java.util.Arrays.copyOf(png,8)))
                        throw new IllegalStateException("Invalid PNG.");
                    UUID imageId = history.save(job.owner,prompt,png);
                    job.state = new Status(id,"completed","completed",null,null,imageId,null);
                    return;
                }
                if ("failed".equals(response.status()) || "cancelled".equals(response.status())) {
                    terminal = true;
                    throw new IllegalStateException("Inference failed.");
                }
                var p = response.progress();
                job.state = new Status(id,response.status(),p==null?"preparing":p.stage(),
                    p!=null && "steps".equals(p.unit())?p.completed():null,
                    p!=null && "steps".equals(p.unit())?p.total():null,null,null);
                Thread.sleep(1000);
            }
            throw new IllegalStateException("Generation timed out.");
        } catch (Exception ex) {
            // Do not log prompts, response bodies, credentials or image payloads.
            if (ex instanceof org.springframework.web.client.RestClientResponseException http) {
                log.error("Image job {} failed: provider HTTP status {}", id, http.getStatusCode());
            } else {
                log.error("Image job {} failed: {}", id, ex.getClass().getName());
                for (var frame : ex.getStackTrace()) {
                    if (frame.getClassName().startsWith("com.ai.")) {
                        log.error("Failure location: {}", frame);
                        break;
                    }
                }
            }
            job.state = new Status(id,"failed","failed",null,null,null,"Image generation did not complete. Check local inference logs.");
            if (nativeId!=null && !terminal) {
                try { client.post().uri("/sdcpp/v1/jobs/{id}/cancel",nativeId).retrieve().toBodilessEntity(); }
                catch (RuntimeException ignored) {}
            }
            if (ex instanceof InterruptedException) Thread.currentThread().interrupt();
        } finally { slot.release(); }
    }
    @PreDestroy void shutdown() { worker.shutdownNow(); }
}
