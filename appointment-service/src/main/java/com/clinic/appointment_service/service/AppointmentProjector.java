package com.clinic.appointment_service.service;

import com.clinic.appointment_service.dto.DoctorScheduleView;
import com.clinic.appointment_service.dto.PatientView;
import com.clinic.appointment_service.entity.Appointment;
import com.clinic.appointment_service.entity.AppointmentView;
import com.clinic.appointment_service.repository.AppointmentRepository;
import com.clinic.appointment_service.repository.AppointmentViewRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;

@Slf4j
@Component
@RequiredArgsConstructor
public class AppointmentProjector {

    private final AppointmentRepository appointmentRepository;
    private final AppointmentViewRepository viewRepository;

    // 建立或覆蓋整筆讀取資料（建立預約、重建時使用）
    public void upsert(Appointment a, PatientView p, DoctorScheduleView s) {
        try {
            AppointmentView v = viewRepository.findById(a.getId()).orElseGet(AppointmentView::new);
            v.setAppointmentId(a.getId());
            v.setPatientIdNumber(a.getPatientIdNumber());
            v.setScheduleId(a.getScheduleId());
            v.setStatus(a.getStatus());
            v.setFailReason(a.getFailReason());
            if (p != null) {
                v.setPatientName(p.getName());
            }
            if (s != null) {
                v.setDoctorId(s.getDoctorId());
                v.setDoctorName(s.getDoctorName());
                v.setDepartment(s.getDepartment());
                v.setWorkDate(s.getWorkDate());
                v.setShiftType(s.getShiftType());
                v.setStartTime(s.getStartTime());
                v.setEndTime(s.getEndTime());
            }
            v.setSnapshotComplete(v.getPatientName() != null && v.getDoctorId() != null);
            v.setUpdatedAt(LocalDateTime.now());
            viewRepository.save(v);
        } catch (Exception e) {
            // 讀取端失敗不能影響掛號本身，之後由修復排程補上
            log.error("寫入預約讀取資料失敗 appointmentId={}: {}", a.getId(), e.getMessage());
        }
    }

    // 只同步狀態（結果回寫、逾時、取消、死信時使用）
    public void syncStatus(Long appointmentId) {
        try {
            Appointment a = appointmentRepository.findById(appointmentId).orElse(null);
            if (a == null) return;
            AppointmentView v = viewRepository.findById(appointmentId).orElse(null);
            if (v == null) {
                log.warn("預約 {} 尚無讀取資料，等待修復排程補上", appointmentId);
                return;
            }
            v.setStatus(a.getStatus());
            v.setFailReason(a.getFailReason());
            v.setUpdatedAt(LocalDateTime.now());
            viewRepository.save(v);
        } catch (Exception e) {
            log.error("同步預約狀態失敗 appointmentId={}: {}", appointmentId, e.getMessage());
        }
    }

}
