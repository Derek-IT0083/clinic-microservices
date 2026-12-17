package com.clinic.appointment_service.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class AppointmentResultMessage {
    private Long appointmentId;
    private boolean success;
    private String reason;
}