package com.clinic.appointment_service.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.support.converter.MessageConverter;
import org.springframework.context.annotation.Bean;

class RabbitConfigTest {

    @Test
    void everyWorkQueueDeadLettersIntoAnExistingDlq() throws Exception {
        RabbitConfig config = new RabbitConfig();
        List<Object> beans = new ArrayList<>();
        for (Method m : RabbitConfig.class.getDeclaredMethods()) {
            if (m.isAnnotationPresent(Bean.class)) {
                m.setAccessible(true);
                beans.add(m.invoke(config));
            }
        }
        List<Queue> queues = beans.stream().filter(Queue.class::isInstance).map(Queue.class::cast).toList();
        Set<String> names = queues.stream().map(Queue::getName).collect(Collectors.toSet());

        assertThat(queues).isNotEmpty().allMatch(Queue::isDurable);
        for (Queue q : queues) {
            if (q.getName().endsWith(".queue")) {
                assertThat(q.getArguments()).containsEntry("x-dead-letter-exchange", "clinic.dlx");
                assertThat(names).contains((String) q.getArguments().get("x-dead-letter-routing-key"));
            }
        }
        assertThat(beans.stream().filter(Binding.class::isInstance).count()).isPositive();
        assertThat(beans).anyMatch(MessageConverter.class::isInstance);
    }
}