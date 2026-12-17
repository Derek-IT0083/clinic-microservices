package com.clinic.appointment_service.config;

import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.amqp.support.converter.Jackson2JsonMessageConverter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.support.converter.MessageConverter;

@Configuration
public class RabbitConfig {
    public static final String EXCHANGE = "clinic.exchange";
    public static final String DLX = "clinic.dlx";

    public static final String REQUEST_QUEUE = "appointment.requested.queue";
    public static final String REQUEST_DLQ = "appointment.requested.dlq";
    public static final String RESULT_QUEUE = "appointment.result.queue";
    public static final String RESULT_DLQ = "appointment.result.dlq";

    public static final String REQUEST_KEY = "appointment.requested";
    public static final String RESULT_KEY = "appointment.result";

    public static final String RELEASE_QUEUE = "appointment.release.queue";
    public static final String RELEASE_DLQ = "appointment.release.dlq";
    public static final String RELEASE_KEY = "appointment.release";

    @Bean TopicExchange clinicExchange() { return new TopicExchange(EXCHANGE); }
    @Bean DirectExchange deadLetterExchange() { return new DirectExchange(DLX); }

    @Bean Queue requestQueue() {
        return QueueBuilder.durable(REQUEST_QUEUE)
                .withArgument("x-dead-letter-exchange", DLX)
                .withArgument("x-dead-letter-routing-key", REQUEST_DLQ).build();
    }
    @Bean Queue resultQueue() {
        return QueueBuilder.durable(RESULT_QUEUE)
                .withArgument("x-dead-letter-exchange", DLX)
                .withArgument("x-dead-letter-routing-key", RESULT_DLQ).build();
    }
    @Bean Queue requestDlq() { return QueueBuilder.durable(REQUEST_DLQ).build(); }
    @Bean Queue resultDlq() { return QueueBuilder.durable(RESULT_DLQ).build(); }

    @Bean Binding requestBinding() {
        return BindingBuilder.bind(requestQueue()).to(clinicExchange()).with(REQUEST_KEY);
    }
    @Bean Binding resultBinding() {
        return BindingBuilder.bind(resultQueue()).to(clinicExchange()).with(RESULT_KEY);
    }
    @Bean Binding requestDlqBinding() {
        return BindingBuilder.bind(requestDlq()).to(deadLetterExchange()).with(REQUEST_DLQ);
    }
    @Bean Binding resultDlqBinding() {
        return BindingBuilder.bind(resultDlq()).to(deadLetterExchange()).with(RESULT_DLQ);
    }

    @Bean MessageConverter jsonMessageConverter() { return new Jackson2JsonMessageConverter(); }

    @Bean Queue releaseQueue() {
        return QueueBuilder.durable(RELEASE_QUEUE)
                .withArgument("x-dead-letter-exchange", DLX)
                .withArgument("x-dead-letter-routing-key", RELEASE_DLQ).build();
    }
    @Bean Queue releaseDlq() { return QueueBuilder.durable(RELEASE_DLQ).build(); }
    @Bean Binding releaseBinding() {
        return BindingBuilder.bind(releaseQueue()).to(clinicExchange()).with(RELEASE_KEY);
    }
    @Bean Binding releaseDlqBinding() {
        return BindingBuilder.bind(releaseDlq()).to(deadLetterExchange()).with(RELEASE_DLQ);
    }

}
