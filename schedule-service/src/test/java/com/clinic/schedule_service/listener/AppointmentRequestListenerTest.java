package com.clinic.schedule_service.listener;

import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.clinic.schedule_service.config.RabbitConfig;
import com.clinic.schedule_service.dto.AppointmentReleaseMessage;
import com.clinic.schedule_service.dto.AppointmentRequestMessage;
import com.clinic.schedule_service.dto.AppointmentResultMessage;
import com.clinic.schedule_service.service.ScheduleBookingService;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.rabbit.core.RabbitTemplate;

class AppointmentRequestListenerTest {

    private final ScheduleBookingService booking = mock(ScheduleBookingService.class);
    private final RabbitTemplate rabbit = mock(RabbitTemplate.class);
    private final AppointmentRequestListener listener = new AppointmentRequestListener(booking, rabbit);

    @Test
    void requestIsProcessedAndResultPublished() {
        var msg = new AppointmentRequestMessage(1L, 6L);
        var result = new AppointmentResultMessage(1L, true, null);
        when(booking.process(msg)).thenReturn(result);

        listener.onRequest(msg);

        verify(rabbit).convertAndSend(eq(RabbitConfig.EXCHANGE), eq(RabbitConfig.RESULT_KEY), same(result));
    }

    @Test
    void releaseMessageIsDelegated() {
        var msg = new AppointmentReleaseMessage(1L, 6L);
        listener.onRelease(msg);
        verify(booking).release(msg);
    }
}
