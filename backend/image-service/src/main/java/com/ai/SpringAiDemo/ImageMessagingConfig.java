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
    org.springframework.amqp.rabbit.connection.CachingConnectionFactory imageRabbitConnectionFactory(
            @org.springframework.beans.factory.annotation.Value("${AI_IMAGE_BROKER_HOST:127.0.0.1}") String host,
            @org.springframework.beans.factory.annotation.Value("${AI_IMAGE_BROKER_PORT:5673}") int port,
            @org.springframework.beans.factory.annotation.Value("${AI_IMAGE_BROKER_USER:ai_studio}") String username,
            @org.springframework.beans.factory.annotation.Value("${RABBITMQ_PASSWORD:}") String password,
            @org.springframework.beans.factory.annotation.Value("${AI_IMAGE_BROKER_VHOST:ai_studio}") String virtualHost) {
        if (password == null || password.isBlank()) {
            throw new IllegalStateException("Image broker password is missing.");
        }
        var raw = new com.rabbitmq.client.ConnectionFactory();
        raw.setHost(host);
        raw.setPort(port);
        raw.setUsername(username);
        raw.setPassword(password);
        raw.setVirtualHost(virtualHost);
        var factory = new org.springframework.amqp.rabbit.connection.CachingConnectionFactory(raw);
        factory.setAddresses(host + ":" + port);
        factory.setHost(host);
        factory.setPort(port);
        org.slf4j.LoggerFactory.getLogger(ImageMessagingConfig.class)
                .info("Configured image broker endpoint {}:{}, virtual host {}", host, port, virtualHost);
        factory.setUsername(username);
        factory.setPassword(password);
        factory.setVirtualHost(virtualHost);
        factory.setConnectionTimeout(5000);
        factory.setPublisherConfirmType(org.springframework.amqp.rabbit.connection.CachingConnectionFactory.ConfirmType.CORRELATED);
        factory.setPublisherReturns(true);
        return factory;
    }

    @Bean
    RabbitAdmin imageRabbitAdmin(@org.springframework.beans.factory.annotation.Qualifier("imageRabbitConnectionFactory") org.springframework.amqp.rabbit.connection.ConnectionFactory connectionFactory) {
        return new RabbitAdmin(connectionFactory);
    }

    @Bean
    org.springframework.amqp.rabbit.core.RabbitTemplate imageRabbitTemplate(
            @org.springframework.beans.factory.annotation.Qualifier("imageRabbitConnectionFactory")
            org.springframework.amqp.rabbit.connection.ConnectionFactory connectionFactory) {
        var template = new org.springframework.amqp.rabbit.core.RabbitTemplate(connectionFactory);
        template.setMandatory(true);
        return template;
    }

    @Bean
    org.springframework.amqp.rabbit.listener.SimpleMessageListenerContainer imageJobConsumer(
            @org.springframework.beans.factory.annotation.Qualifier("imageRabbitConnectionFactory")
            org.springframework.amqp.rabbit.connection.ConnectionFactory connectionFactory,
            ImageJobService jobs) {
        var container = new org.springframework.amqp.rabbit.listener.SimpleMessageListenerContainer(connectionFactory);
        container.setQueueNames(QUEUE);
        container.setConcurrentConsumers(1);
        container.setMaxConcurrentConsumers(1);
        container.setPrefetchCount(1);
        container.setAcknowledgeMode(org.springframework.amqp.core.AcknowledgeMode.AUTO);
        container.setDefaultRequeueRejected(false);
        container.setAutoStartup(false);
        container.setMessageListener((org.springframework.amqp.core.MessageListener) message -> {
            UUIDHolder.consume(message, jobs);
        });
        return container;
    }

    private static class UUIDHolder {
        static void consume(org.springframework.amqp.core.Message message, ImageJobService jobs) {
            java.util.UUID id;
            try {
                if (message.getBody().length != 36) throw new IllegalArgumentException();
                id = java.util.UUID.fromString(new String(message.getBody(), java.nio.charset.StandardCharsets.UTF_8));
            } catch (IllegalArgumentException ex) {
                throw new org.springframework.amqp.AmqpRejectAndDontRequeueException("Invalid job identifier");
            }
            try {
                jobs.process(id);
            } catch (org.springframework.dao.DataAccessException ex) {
                try { Thread.sleep(5000); }
                catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); }
                throw new org.springframework.amqp.ImmediateRequeueAmqpException("Database unavailable",ex);
            }
        }
    }

    @Bean
    ApplicationRunner verifyImageBroker(RabbitAdmin admin,
            @org.springframework.beans.factory.annotation.Qualifier("imageJobConsumer")
            org.springframework.amqp.rabbit.listener.SimpleMessageListenerContainer consumer,
            ImageOutboxDispatcher dispatcher) {
        return args -> {
            admin.initialize();
            if (admin.getQueueInfo(QUEUE) == null || admin.getQueueInfo(DEAD_QUEUE) == null) {
                throw new IllegalStateException("Image job queues are unavailable.");
            }
            org.slf4j.LoggerFactory.getLogger(ImageMessagingConfig.class).info("Image broker queues verified");
            consumer.start();
            dispatcher.start();
        };
    }
}
