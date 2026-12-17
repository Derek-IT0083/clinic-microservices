package com.clinic.appointment_service.dto;

import lombok.Data;

@Data
public class StaffAppointmentView {
    private Long appointmentId;
    private String status;
    private String failReason;
    private String patientIdNumber;
    private String patientName;
    private Long scheduleId;
    private String doctorName;
    private String department;
    private String workDate;
    private String shiftType;
    private String startTime;
    private String endTime;
    private boolean partial;   // true 代表有欄位因為查詢失敗而缺少
}