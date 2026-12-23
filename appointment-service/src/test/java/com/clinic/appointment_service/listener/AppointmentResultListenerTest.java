package com.clinic.appointment_service.listener;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import com.clinic.appointment_service.dto.AppointmentRequestMessage;
import com.clinic.appointment_service.dto.AppointmentResultMessage;
import com.clinic.appointment_service.service.AppointmentService;
import org.junit.jupiter.api.Test;

class AppointmentResultListenerTest {

    private final AppointmentService service = mock(AppointmentService.class);
    private final AppointmentResultListener listener = new AppointmentResultListener(service);

    @Test
    void resultIsApplied() {
        var msg = new AppointmentResultMessage(1L, true, null);
        listener.onResult(msg);
        verify(service).applyResult(msg);
    }

    @Test
    void deadRequestMarksTheAppointmentFailed() {
        listener.onRequestDead(new AppointmentRequestMessage(1L, 6L));
        verify(service).markFailed(1L, "排班服務處理失敗，請稍後重新掛號");
    }

    @Test
    void deadResultIsHandled() {
        var msg = new AppointmentResultMessage(1L, true, null);
        listener.onResultDead(msg);
        verify(service).handleDeadResult(msg);
    }
}