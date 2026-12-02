package com.ai.SpringAiDemo;

import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Declarables;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.rabbit.core.RabbitAdmin;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class ImageMessagingConfig {
    public static final String EXCHANGE = "ai.image.jobs";
    public static final String QUEUE = "ai.image.generate";
    public static final String ROUTING_KEY = "generate";
    public static final String DEAD_EXCHANGE = "ai.image.dead";
    public static final String DEAD_QUEUE = "ai.image.generate.dead";
    public static final String DEAD_KEY = "failed";

    @Bean
    Declarables imageJobTopology() {
        DirectExchange exchange = new DirectExchange(EXCHANGE, true, false);
        DirectExchange dead = new DirectExchange(DEAD_EXCHANGE, true, false);
        Queue queue = QueueBuilder.durable(QUEUE)
                .deadLetterExchange(DEAD_EXCHANGE)
                .deadLetterRoutingKey(DEAD_KEY)
                .build();
        Queue deadQueue = QueueBuilder.durable(DEAD_QUEUE).build();
        Binding generate = BindingBuilder.bind(queue).to(exchange).with(ROUTING_KEY);
        Binding failed = BindingBuilder.bind(deadQueue).to(dead).with(DEAD_KEY);
        return new Declarables(exchange, dead, queue, deadQueue, generate, failed);
    }

    @Bean
    RabbitAdmin imageRabbitAdmin(org.springframework.amqp.rabbit.connection.ConnectionFactory connectionFactory) {
        return new RabbitAdmin(connectionFactory);
    }

    @Bean
    ApplicationRunner verifyImageBroker(RabbitAdmin admin) {
        return args -> {
            admin.initialize();
            if (admin.getQueueInfo(QUEUE) == null || admin.getQueueInfo(DEAD_QUEUE) == null) {
                throw new IllegalStateException("Image job queues are unavailable.");
            }
        };
    }
}
