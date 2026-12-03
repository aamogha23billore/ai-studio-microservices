package com.ai.SpringAiDemo;

import java.util.Base64;
import java.util.UUID;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

@Service
public class ImagePayloadCache {
    private static final org.slf4j.Logger log=org.slf4j.LoggerFactory.getLogger(ImagePayloadCache.class);
    private final ImageHistoryRepository history;
    private final StringRedisTemplate redis;
    private final boolean enabled;
    private final io.micrometer.core.instrument.MeterRegistry metrics;
    private static final Duration TTL=Duration.ofMinutes(5);
    public ImagePayloadCache(ImageHistoryRepository history,StringRedisTemplate redis,
            @Value("${ai.image.cache.enabled:false}") boolean enabled, io.micrometer.core.instrument.MeterRegistry metrics) {
        this.history=history; this.redis=redis; this.enabled=enabled; this.metrics=metrics;
    }
    private void count(String outcome) { metrics.counter("ai.image.cache.events", "outcome", outcome).increment(); }
    private String key(String owner,UUID id) {
        return "ai-studio:png:v1:"+Base64.getUrlEncoder().withoutPadding()
            .encodeToString(owner.getBytes(java.nio.charset.StandardCharsets.UTF_8))+":"+id;
    }
    public byte[] read(String owner,UUID id) {
        if (!enabled) { count("disabled"); return history.read(owner,id); }
        // Cache entries never grant access: current ownership/existence must be verified.
        if (!history.exists(owner,id)) return null;
        String key=key(owner,id);
        try {
            String encoded=redis.opsForValue().get(key);
            if (encoded!=null && encoded.length()<=2796204) {
                byte[] bytes=Base64.getDecoder().decode(encoded);
                if (bytes.length>=8 && bytes.length<=2097152) { count("hit"); return bytes; }
            }
        } catch (RuntimeException ex) {
            count("read_error");
            log.debug("Image cache read unavailable: {}",ex.getClass().getSimpleName());
        }
        count("miss");
        byte[] bytes=history.read(owner,id);
        if (bytes!=null) {
            try { redis.opsForValue().set(key,Base64.getEncoder().encodeToString(bytes),TTL); }
            catch (RuntimeException ex) { count("write_error"); log.debug("Image cache write unavailable: {}",ex.getClass().getSimpleName()); }
        }
        return bytes;
    }
    public boolean delete(String owner,UUID id) {
        if (!history.delete(owner,id)) return false;
        if (enabled) {
            try { redis.delete(key(owner,id)); }
            catch (RuntimeException ex) { count("eviction_error"); log.debug("Image cache eviction unavailable: {}",ex.getClass().getSimpleName()); }
        }
        return true;
    }
}
