package com.clinic.appointment_service.repository;

import com.clinic.appointment_service.entity.Appointment;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;

@Repository
public interface AppointmentRepository extends JpaRepository<Appointment, Long> {

    // 1. 根據病人身分證字號查詢所有掛號紀錄
    List<Appointment> findByPatientIdNumber(String patientIdNumber);

    // 2. 根據排班 ID 查詢該診次的所有掛號紀錄
    List<Appointment> findByScheduleId(Long scheduleId);

    // 3. 根據病人身分證字號、排班 ID 和狀態查詢掛號紀錄
    boolean existsByPatientIdNumberAndScheduleIdAndStatusIn(
            String patientIdNumber, Long scheduleId, Collection<String> statuses);

    // 4. 根據排班 ID 列出所有掛號紀錄（用於查詢多個排班的掛號紀錄）
    List<Appointment> findByScheduleIdIn(Collection<Long> scheduleIds);
    
    List<Appointment> findByStatusAndAppointmentTimeBefore(String status, LocalDateTime time);

    @Modifying(clearAutomatically = true)
    @Query("update Appointment a set a.status = :newStatus, a.failReason = :reason " +
           "where a.id = :id and a.status = :expected")
    int transition(@Param("id") Long id, @Param("expected") String expected,
                   @Param("newStatus") String newStatus, @Param("reason") String reason);

    @Query("select a.status from Appointment a where a.id = :id")
    String findStatusById(@Param("id") Long id);

    @Query("select a from Appointment a where a.id not in (select v.appointmentId from AppointmentView v)")
    List<Appointment> findWithoutView();
}