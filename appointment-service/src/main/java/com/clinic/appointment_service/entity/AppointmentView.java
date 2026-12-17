package com.clinic.appointment_service.entity;

import jakarta.persistence.*;
import lombok.Data;
import java.time.LocalDateTime;

@Entity
@Table(name = "appointment_views", indexes = {
        @Index(name = "idx_view_patient", columnList = "patient_id_number"),
        @Index(name = "idx_view_schedule", columnList = "schedule_id"),
        @Index(name = "idx_view_doctor_date", columnList = "doctor_id,work_date")
})
@Data
public class AppointmentView {

    @Id
    private Long appointmentId;          // 與 appointments.id 相同，不自動產生

    private String patientIdNumber;
    private String patientName;
    private Long scheduleId;
    private String doctorId;
    private String doctorName;
    private String department;
    private String workDate;             // yyyy-MM-dd
    private String shiftType;
    private String startTime;
    private String endTime;

    private String status;
    private String failReason;

    private boolean snapshotComplete;    // false = 建立時有欄位沒取到，之後會補
    private LocalDateTime updatedAt;

}
