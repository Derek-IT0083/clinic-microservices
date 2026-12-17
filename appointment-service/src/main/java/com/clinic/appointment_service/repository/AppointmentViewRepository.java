package com.clinic.appointment_service.repository;

import com.clinic.appointment_service.entity.AppointmentView;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface AppointmentViewRepository extends JpaRepository<AppointmentView, Long> {
    List<AppointmentView> findByPatientIdNumberOrderByAppointmentIdDesc(String patientIdNumber);
    List<AppointmentView> findByScheduleIdOrderByAppointmentIdDesc(Long scheduleId);
    List<AppointmentView> findByDoctorIdAndWorkDateOrderByAppointmentIdDesc(String doctorId, String workDate);
    List<AppointmentView> findBySnapshotCompleteFalse();
}