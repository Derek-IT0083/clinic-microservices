package com.clinic.schedule_service.repository;

import com.clinic.schedule_service.entity.ProcessedAppointment;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ProcessedAppointmentRepository extends JpaRepository<ProcessedAppointment, Long> {}