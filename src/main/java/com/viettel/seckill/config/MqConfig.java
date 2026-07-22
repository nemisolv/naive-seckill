package com.viettel.seckill.config;

import org.springframework.amqp.core.*;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.amqp.support.converter.JacksonJsonMessageConverter;
import org.springframework.amqp.support.converter.MessageConverter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class MqConfig {

    public static final String ORDER_QUEUE = "seckill.order";

    @Bean
    Queue orderQueue() {
        return QueueBuilder.durable(ORDER_QUEUE)
                .deadLetterExchange("seckill.dlx").build();
    }
    @Bean
    DirectExchange dlx() { return new DirectExchange("seckill.dlx"); }
    @Bean Queue dlq() { return QueueBuilder.durable("seckill.order.dlq").build(); }
    @Bean
    Binding dlqBind() { return BindingBuilder.bind(dlq()).to(dlx()).with(ORDER_QUEUE); }

    // shared converter: RabbitTemplate (producer) + listener container (consumer), single-bean autowire
    @Bean
    MessageConverter jsonMessageConverter() {
        return new JacksonJsonMessageConverter();
    }

    @Bean
    RabbitTemplate rabbitTemplate(ConnectionFactory connectionFactory, MessageConverter jsonMessageConverter) {
        RabbitTemplate template = new RabbitTemplate(connectionFactory);
        template.setMessageConverter(jsonMessageConverter);
        template.setMandatory(true);
        return template;
    }
}