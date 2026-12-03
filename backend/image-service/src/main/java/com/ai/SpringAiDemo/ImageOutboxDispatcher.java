package com.ai.SpringAiDemo;

import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import jakarta.annotation.PreDestroy;
import org.springframework.stereotype.Component;

@Component
public class ImageOutboxDispatcher {
    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(ImageOutboxDispatcher.class);
    private final ImageOutboxPublisher publisher;
    private final ScheduledExecutorService executor=Executors.newSingleThreadScheduledExecutor();
    public ImageOutboxDispatcher(ImageOutboxPublisher publisher) { this.publisher=publisher; }
    public void start() {
        executor.scheduleWithFixedDelay(() -> {
            try { publisher.publishNext(); }
            catch (RuntimeException ex) { log.warn("Outbox dispatch failed: {}",ex.getClass().getSimpleName()); }
        },0,1000,TimeUnit.MILLISECONDS);
    }
    @PreDestroy void stop() { executor.shutdownNow(); }
}
