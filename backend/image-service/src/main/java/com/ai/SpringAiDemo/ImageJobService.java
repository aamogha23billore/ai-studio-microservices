package com.ai.SpringAiDemo;

import java.util.Base64;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

@Service
public class ImageJobService {
    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(ImageJobService.class);
    private final RestClient client;
    private final ImageJobRepository jobs;
    private final ImageMemoryAdmission memory;
    private final io.micrometer.core.instrument.MeterRegistry metrics;
    public record Status(UUID id, String status, String stage, Integer completed, Integer total, UUID imageId, String error) {}
    public record Submission(String id) {}
    public record Progress(String stage, Integer completed, Integer total, String unit) {}
    public record NativeImage(String b64_json) {}
    public record Result(java.util.List<NativeImage> images) {}
    public record NativeStatus(String status, Progress progress, Result result) {}
    public ImageJobService(ImageJobRepository jobs, ImageMemoryAdmission memory, @org.springframework.beans.factory.annotation.Value("${IMAGE_ENGINE_URL:http://127.0.0.1:7860}") String engineUrl, io.micrometer.core.instrument.MeterRegistry metrics) {
        this.jobs = jobs;
        this.memory = memory;
        this.metrics = metrics;
        var factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(5000);
        factory.setReadTimeout(15000);
        client = RestClient.builder().baseUrl(engineUrl).requestFactory(factory).build();
    }
    public Status submit(String owner, String prompt) { return jobs.create(owner,prompt); }
    public Status status(String owner, UUID id) { return jobs.status(owner,id); }

    public java.util.List<Status> active(String owner) { return jobs.active(owner); }
    public java.util.List<ImageJobRepository.FailedJob> retryable(String owner) { return jobs.retryable(owner); }
    public Status retry(String owner, UUID id) { return jobs.retry(owner,id); }

    // The single RabbitMQ consumer invokes this method synchronously.
    public void process(UUID id) {
        var job = jobs.find(id);
        if (job == null || java.util.Set.of("completed","failed","cancelled").contains(job.status())) return;
        boolean fresh = "queued".equals(job.status());
        if (fresh) {
            try {
                if (!memory.allowsNewInference()) {
                    jobs.waitingForMemory(id);
                    metrics.counter("ai.image.memory.deferrals").increment();
                    Thread.sleep(10000);
                    throw new org.springframework.amqp.ImmediateRequeueAmqpException("Waiting for available memory");
                }
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                throw new org.springframework.amqp.ImmediateRequeueAmqpException("Worker interrupted before admission",ex);
            }
            if (!jobs.claim(id)) return;
        }
        if (!fresh && job.nativeJobId()==null) {
            jobs.fail(id,"Interrupted before inference ID was saved. Submit a new request.");
            throw new org.springframework.amqp.AmqpRejectAndDontRequeueException("Interrupted submission");
        }
        String prompt=job.prompt();
        String nativeId = job.nativeJobId();
        boolean terminal = false;
        long started = System.nanoTime();
        try {
            if (nativeId == null) {
            var submission = client.post().uri("/sdcpp/v1/img_gen").contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("prompt",prompt,"width",512,"height",512,"batch_count",1,"seed",-1,"preview","none","output_format","png",
                    "sample_params",Map.of("sample_method","euler_a","sample_steps",20)))
                .retrieve().body(Submission.class);
            if (submission == null || submission.id()==null || !submission.id().matches("[A-Za-z0-9_-]{1,128}"))
                throw new IllegalStateException("Invalid job response.");
            nativeId = submission.id();
            if (!jobs.attachNativeJob(id,nativeId)) throw new IllegalStateException("Cannot attach native job.");
            }
            long deadline = System.nanoTime()+TimeUnit.MINUTES.toNanos(15);
            while (System.nanoTime()<deadline) {
                var response = client.get().uri("/sdcpp/v1/jobs/{id}",nativeId).retrieve().body(NativeStatus.class);
                if (response == null || response.status()==null) throw new IllegalStateException("Missing job status.");
                if ("completed".equals(response.status())) {
                    terminal = true;
                    jobs.progress(id,"saving",null,null);
                    if (response.result()==null || response.result().images()==null || response.result().images().size()!=1)
                        throw new IllegalStateException("Missing image.");
                    byte[] png = Base64.getDecoder().decode(response.result().images().getFirst().b64_json());
                    byte[] sig = {(byte)137,80,78,71,13,10,26,10};
                    if (png.length<8 || png.length>2097152 || !java.util.Arrays.equals(sig,java.util.Arrays.copyOf(png,8)))
                        throw new IllegalStateException("Invalid PNG.");
                    if (jobs.complete(id,png)) {
                        metrics.counter("ai.image.job.outcomes", "outcome", "completed").increment();
                        metrics.timer("ai.image.worker.duration", "outcome", "completed").record(System.nanoTime()-started, TimeUnit.NANOSECONDS);
                    }
                    return;
                }
                if ("failed".equals(response.status()) || "cancelled".equals(response.status())) {
                    terminal = true;
                    throw new IllegalStateException("Inference failed.");
                }
                var p = response.progress();
                jobs.progress(id,p==null?"preparing":p.stage(),
                    p!=null && "steps".equals(p.unit())?p.completed():null,
                    p!=null && "steps".equals(p.unit())?p.total():null);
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
            if (ex instanceof InterruptedException) {
                Thread.currentThread().interrupt();
                throw new org.springframework.amqp.ImmediateRequeueAmqpException("Worker interrupted",ex);
            }
            if (ex instanceof org.springframework.dao.DataAccessException) {
                throw new org.springframework.amqp.ImmediateRequeueAmqpException("Database unavailable",ex);
            }
            if (nativeId!=null && !terminal) {
                try { client.post().uri("/sdcpp/v1/jobs/{id}/cancel",nativeId).retrieve().toBodilessEntity(); }
                catch (RuntimeException ignored) {}
            }
            jobs.fail(id,"Image generation did not complete. Check local inference logs.");
            metrics.counter("ai.image.job.outcomes", "outcome", "failed").increment();
            metrics.timer("ai.image.worker.duration", "outcome", "failed").record(System.nanoTime()-started, TimeUnit.NANOSECONDS);
            throw new org.springframework.amqp.AmqpRejectAndDontRequeueException("Image generation failed");
        }
    }
}
