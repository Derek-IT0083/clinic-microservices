package com.clinic.appointment_service.scheduler;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import com.clinic.appointment_service.service.AppointmentService;
import com.clinic.appointment_service.service.ViewRebuildService;
import org.junit.jupiter.api.Test;

class JobsTest {

    @Test
    void timeoutJobExpiresPendingAppointments() {
        AppointmentService service = mock(AppointmentService.class);
        new PendingTimeoutJob(service).run();
        verify(service).expirePending();
    }

    @Test
    void repairJobRebuildsOnlyMissingViews() {
        ViewRebuildService rebuild = mock(ViewRebuildService.class);
        new ViewRepairJob(rebuild).run();
        verify(rebuild).rebuild(false);
    }
}