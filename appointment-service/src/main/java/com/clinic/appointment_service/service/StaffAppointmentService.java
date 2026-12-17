package com.clinic.appointment_service.service;

import com.clinic.appointment_service.dto.StaffAppointmentView;
import com.clinic.appointment_service.entity.AppointmentView;
import com.clinic.appointment_service.repository.AppointmentViewRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
@RequiredArgsConstructor
public class StaffAppointmentService {

    private static final String UNAVAILABLE = "暫時無法取得";

    private final AppointmentViewRepository viewRepository;

    public List<StaffAppointmentView> findByPatient(String idNumber) {
        return toViews(viewRepository.findByPatientIdNumberOrderByAppointmentIdDesc(idNumber));
    }

    public List<StaffAppointmentView> findBySchedule(Long scheduleId) {
        return toViews(viewRepository.findByScheduleIdOrderByAppointmentIdDesc(scheduleId));
    }

    public List<StaffAppointmentView> findByDoctorAndDate(String doctorId, String date) {
        return toViews(viewRepository.findByDoctorIdAndWorkDateOrderByAppointmentIdDesc(doctorId, date));
    }

    private List<StaffAppointmentView> toViews(List<AppointmentView> rows) {
        return rows.stream().map(this::toView).toList();
    }

    private StaffAppointmentView toView(AppointmentView r) {
        StaffAppointmentView v = new StaffAppointmentView();
        v.setAppointmentId(r.getAppointmentId());
        v.setStatus(r.getStatus());
        v.setFailReason(r.getFailReason());
        v.setPatientIdNumber(r.getPatientIdNumber());
        v.setPatientName(r.getPatientName() != null ? r.getPatientName() : UNAVAILABLE);
        v.setScheduleId(r.getScheduleId());
        v.setDoctorName(r.getDoctorName() != null ? r.getDoctorName() : UNAVAILABLE);
        v.setDepartment(r.getDepartment());
        v.setWorkDate(r.getWorkDate());
        v.setShiftType(r.getShiftType());
        v.setStartTime(r.getStartTime());
        v.setEndTime(r.getEndTime());
        v.setPartial(!r.isSnapshotComplete());
        return v;
    }
}