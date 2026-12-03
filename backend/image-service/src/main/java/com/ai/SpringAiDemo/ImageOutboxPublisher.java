package com.ai.SpringAiDemo;

import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ImageOutboxPublisher {
    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(ImageOutboxPublisher.class);
    private final JdbcTemplate jdbc;
    private final RabbitTemplate rabbit;

    public ImageOutboxPublisher(JdbcTemplate jdbc, @Qualifier("imageRabbitTemplate") RabbitTemplate rabbit) {
        this.jdbc = jdbc;
        this.rabbit = rabbit;
    }

    private record Event(UUID id, int attempts) {}

    // Lock one pending event until publication is confirmed or its retry is recorded.
    // A crash after broker confirmation but before commit can cause redelivery.
    @Transactional
    public void publishNext() {
        var events = jdbc.query("""
            SELECT o.job_id,o.attempts FROM image_job_outbox o
            JOIN image_jobs j ON j.id=o.job_id
            WHERE o.published_at IS NULL AND o.next_attempt_at <= now()
              AND j.status='queued'
            ORDER BY o.created_at,o.job_id LIMIT 1 FOR UPDATE OF o SKIP LOCKED
            """,(rs,n)->new Event(rs.getObject("job_id",UUID.class),rs.getInt("attempts")));
        if (events.isEmpty()) return;
        Event event=events.getFirst();
        var props=new MessageProperties();
        props.setContentType(MessageProperties.CONTENT_TYPE_TEXT_PLAIN);
        props.setContentEncoding("UTF-8");
        props.setDeliveryMode(MessageDeliveryMode.PERSISTENT);
        props.setMessageId(event.id().toString());
        var message=new Message(event.id().toString().getBytes(StandardCharsets.UTF_8),props);
        var correlation=new CorrelationData(UUID.randomUUID().toString());
        try {
            rabbit.send(ImageMessagingConfig.EXCHANGE,ImageMessagingConfig.ROUTING_KEY,message,correlation);
            var confirm=correlation.getFuture().get(5,TimeUnit.SECONDS);
            if (!confirm.isAck() || correlation.getReturned()!=null)
                throw new IllegalStateException("Broker did not confirm routed message.");
        } catch (Exception ex) {
            int delay=Math.min(60,1<<Math.min(6,event.attempts()));
            jdbc.update("""
                UPDATE image_job_outbox SET attempts=attempts+1,
                next_attempt_at=now()+(? * interval '1 second') WHERE job_id=?
                """,delay,event.id());
            log.warn("Image outbox publication failed for {}, retry in {}s ({})",
                event.id(),delay,ex.getClass().getSimpleName());
            if (ex instanceof InterruptedException) Thread.currentThread().interrupt();
            return;
        }
        jdbc.update("""
            UPDATE image_job_outbox SET published_at=now(),attempts=attempts+1 WHERE job_id=?
            """,event.id());
        log.info("Image outbox message confirmed for {}",event.id());
    }
}
