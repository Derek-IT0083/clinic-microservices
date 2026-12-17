package com.clinic.schedule_service.listener;

import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.stereotype.Component;

import com.clinic.schedule_service.config.RabbitConfig;
import com.clinic.schedule_service.dto.AppointmentReleaseMessage;
import com.clinic.schedule_service.dto.AppointmentRequestMessage;
import com.clinic.schedule_service.dto.AppointmentResultMessage;
import com.clinic.schedule_service.service.ScheduleBookingService;

import lombok.RequiredArgsConstructor;

@Component
@RequiredArgsConstructor
public class AppointmentRequestListener {
    private final ScheduleBookingService bookingService;
    private final RabbitTemplate rabbitTemplate;

    @RabbitListener(queues = RabbitConfig.REQUEST_QUEUE)
    public void onRequest(AppointmentRequestMessage msg) {
        AppointmentResultMessage result = bookingService.process(msg);
        rabbitTemplate.convertAndSend(RabbitConfig.EXCHANGE, RabbitConfig.RESULT_KEY, result);
    }

    @RabbitListener(queues = RabbitConfig.RELEASE_QUEUE)
    public void onRelease(AppointmentReleaseMessage msg) {
        bookingService.release(msg);
    }

}
