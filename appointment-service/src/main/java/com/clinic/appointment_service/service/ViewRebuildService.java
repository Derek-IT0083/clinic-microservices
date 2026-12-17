package com.clinic.appointment_service.service;

import com.clinic.appointment_service.dto.DoctorScheduleView;
import com.clinic.appointment_service.dto.PatientView;
import com.clinic.appointment_service.entity.Appointment;
import com.clinic.appointment_service.repository.AppointmentRepository;
import com.clinic.appointment_service.repository.AppointmentViewRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;

import java.util.*;

@Slf4j
@Service
@RequiredArgsConstructor
public class ViewRebuildService {

    private final AppointmentRepository appointmentRepository;
    private final AppointmentViewRepository viewRepository;
    private final AppointmentProjector projector;
    private final RestTemplate restTemplate;

    @Value("${services.patient-url}")
    private String patientUrl;
    @Value("${services.schedule-url}")
    private String scheduleUrl;

    // all=true：全部重建（資料可能過時時用）；false：只補缺漏或不完整的
    public int rebuild(boolean all) {
        List<Appointment> targets;
        if (all) {
            targets = appointmentRepository.findAll();
        } else {
            Set<Long> ids = new HashSet<>();
            appointmentRepository.findWithoutView().forEach(a -> ids.add(a.getId()));
            viewRepository.findBySnapshotCompleteFalse().forEach(v -> ids.add(v.getAppointmentId()));
            targets = ids.isEmpty() ? List.of() : appointmentRepository.findAllById(ids);
        }

        Map<String, Optional<PatientView>> patients = new HashMap<>();
        Map<Long, Optional<DoctorScheduleView>> schedules = new HashMap<>();
        for (Appointment a : targets) {
            PatientView p = patients.computeIfAbsent(a.getPatientIdNumber(),
                    k -> fetch(patientUrl + "/api/patients/id-number/" + k, PatientView.class)).orElse(null);
            DoctorScheduleView s = schedules.computeIfAbsent(a.getScheduleId(),
                    k -> fetch(scheduleUrl + "/api/internal/schedules/" + k, DoctorScheduleView.class)).orElse(null);
            projector.upsert(a, p, s);
        }
        if (!targets.isEmpty()) log.info("已重建 {} 筆預約讀取資料 (all={})", targets.size(), all);
        return targets.size();
    }

    private <T> Optional<T> fetch(String url, Class<T> type) {
        try {
            return Optional.ofNullable(restTemplate.getForObject(url, type));
        } catch (RestClientException e) {
            log.warn("重建時查詢失敗 {}: {}", url, e.getMessage());
            return Optional.empty();
        }
    }
}