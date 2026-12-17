package com.clinic.schedule_service.entity;

import java.time.LocalDateTime;

import jakarta.persistence.Entity;
import lombok.Data;
import lombok.NoArgsConstructor;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "processed_appointments")
@Data @NoArgsConstructor

public class ProcessedAppointment {
    @Id
    private Long appointmentId;   // 不自動產生，用預約 ID 當主鍵
    private Long scheduleId;
    private boolean success;
    private String reason;
    private LocalDateTime processedAt = LocalDateTime.now();
    private Boolean released = false;

    public ProcessedAppointment(Long appointmentId, Long scheduleId, boolean success, String reason) {
        this.appointmentId = appointmentId;
        this.scheduleId = scheduleId;
        this.success = success;
        this.reason = reason;
    }

}

