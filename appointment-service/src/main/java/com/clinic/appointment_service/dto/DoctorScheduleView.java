package com.clinic.appointment_service.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.Data;

@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class DoctorScheduleView {
    private Long id;
    private Integer availableSlots;
    private String doctorId;
    private String doctorName;
    private String department;
    private String workDate;
    private String shiftType;
    private String startTime;
    private String endTime;

}
