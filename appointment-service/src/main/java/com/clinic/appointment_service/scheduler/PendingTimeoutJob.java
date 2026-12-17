package com.clinic.appointment_service.scheduler;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.clinic.appointment_service.service.AppointmentService;

import lombok.RequiredArgsConstructor;

@Component
@RequiredArgsConstructor
public class PendingTimeoutJob {
    private final AppointmentService appointmentService;

    @Scheduled(fixedDelayString = "${appointment.timeout.check-interval-ms:30000}")
    public void run() {
        appointmentService.expirePending();
    }

}
