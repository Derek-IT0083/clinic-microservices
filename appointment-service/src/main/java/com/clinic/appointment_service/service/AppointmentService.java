package com.clinic.appointment_service.service;

import com.clinic.appointment_service.config.RabbitConfig;
import com.clinic.appointment_service.dto.AppointmentReleaseMessage;
import com.clinic.appointment_service.dto.AppointmentRequestMessage;
import com.clinic.appointment_service.dto.AppointmentResultMessage;
import com.clinic.appointment_service.entity.Appointment;
import com.clinic.appointment_service.entity.AppointmentStatus;
import com.clinic.appointment_service.repository.AppointmentRepository;
import com.clinic.appointment_service.dto.DoctorScheduleView;
import com.clinic.appointment_service.dto.PatientView;

import org.springframework.amqp.AmqpException;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.beans.factory.annotation.Value;

import java.time.LocalDateTime;
import java.util.List;

import lombok.extern.slf4j.Slf4j;

@Slf4j
@Service
public class AppointmentService {

    @Autowired private AppointmentRepository appointmentRepository;
    @Autowired private RestTemplate restTemplate;
    @Autowired private RabbitTemplate rabbitTemplate;
    @Autowired private AppointmentProjector projector;

    @Value("${services.patient-url}")
    private String patientUrl;
    @Value("${services.schedule-url}")
    private String scheduleUrl;
    
    // 1. 建立掛號
    public Appointment createAppointment(String idNumber, Long scheduleId) {
        PatientView patient = verifyPatient(idNumber);
        DoctorScheduleView schedule = checkSlotsAvailable(scheduleId);

        if (appointmentRepository.existsByPatientIdNumberAndScheduleIdAndStatusIn(
                idNumber, scheduleId, List.of(AppointmentStatus.PENDING, AppointmentStatus.CONFIRMED))) {
            throw new RuntimeException("您已掛號過此診次");
        }

        Appointment appointment = new Appointment();
        appointment.setPatientIdNumber(idNumber);
        appointment.setScheduleId(scheduleId);
        appointment.setAppointmentTime(LocalDateTime.now());
        appointment.setStatus(AppointmentStatus.PENDING);
        appointment = appointmentRepository.save(appointment);

        projector.upsert(appointment, patient, schedule);   // 讀取端快照

        try {
            rabbitTemplate.convertAndSend(RabbitConfig.EXCHANGE, RabbitConfig.REQUEST_KEY,
                    new AppointmentRequestMessage(appointment.getId(), scheduleId));
        } catch (AmqpException e) {
            appointment.setStatus(AppointmentStatus.FAILED);
            appointment.setFailReason("訊息系統暫時無法使用");
            appointmentRepository.save(appointment);
            projector.syncStatus(appointment.getId());
            throw new RuntimeException("系統忙碌中，請稍後再試");
        }
        return appointment;
    }

    // 2. 確認病人存在，若不存在則拋出例外
    private PatientView verifyPatient(String idNumber) {
        try {
            PatientView p = restTemplate.getForObject(
                    patientUrl + "/api/patients/id-number/" + idNumber, PatientView.class);
            if (p == null) {
                throw new RuntimeException("找不到該病人資料，無法掛號");
            }
            return p;
        } catch (HttpClientErrorException.NotFound e) {
            throw new RuntimeException("找不到該病人資料，無法掛號");
        } catch (RestClientException e) {
            log.warn("呼叫病人服務失敗: {}", e.toString());
            throw new RuntimeException("病人服務暫時無法使用，請稍後再試");
        }
    }

    // 3. 建立預約前先檢查名額，額滿就快速失敗（最終仍以 schedule-service 的原子扣名額為準）
    private DoctorScheduleView checkSlotsAvailable(Long scheduleId) {
        try {
            DoctorScheduleView schedule = restTemplate.getForObject(
                    scheduleUrl + "/api/internal/schedules/" + scheduleId,
                    DoctorScheduleView.class);
            if (schedule != null && schedule.getAvailableSlots() != null
                    && schedule.getAvailableSlots() <= 0) {
                throw new RuntimeException("此時段已額滿");
            }
            return schedule;
        } catch (HttpClientErrorException.NotFound e) {
            throw new RuntimeException("找不到指定的排班");
        } catch (RestClientException e) {
            log.warn("查詢排班失敗，略過預檢: {}", e.getMessage());
            return null;
        }
    }

    // 4. 依病人身分證查詢掛號清單
    public List<Appointment> getAppointmentsByPatient(String idNumber) {
        return appointmentRepository.findByPatientIdNumber(idNumber);
    }

    // 5. 依排班 ID 查詢掛號清單
    public List<Appointment> getAppointmentsBySchedule(Long scheduleId) {
        return appointmentRepository.findByScheduleId(scheduleId);
    }

    // 6. 取消掛號
    @Transactional
    public boolean cancelAppointment(Long appointmentId) {
        // 1. 尋找該筆掛號紀錄
        Appointment appointment = appointmentRepository.findById(appointmentId).orElse(null);
        if (appointment == null) {
            throw new RuntimeException("找不到此掛號紀錄");
        }

        // 2. 檢查是否已經取消過
        if ("CANCELLED".equals(appointment.getStatus())) {
            throw new RuntimeException("此掛號已經是取消狀態");
        }

        // 3. 跨服務呼叫 schedule-service 將排班名額加回來
        String incrementUrl = scheduleUrl + "/api/internal/schedules/"
                + appointment.getScheduleId() + "/increment";
        try {
            restTemplate.put(incrementUrl, null);
        } catch (Exception e) {
            throw new RuntimeException("通知排班服務加回名額失敗: " + e.getMessage());
        }

        // 4. 更新掛號狀態為 CANCELLED
        appointment.setStatus("CANCELLED");
        appointmentRepository.save(appointment);
        projector.syncStatus(appointment.getId());
        return true;

    }
    
    // 6. 處理排班服務回傳的結果
    @Transactional
    public void applyResult(AppointmentResultMessage msg) {
        Appointment a = appointmentRepository.findById(msg.getAppointmentId()).orElse(null);
        if (a == null) { log.warn("收到未知預約的結果: {}", msg.getAppointmentId()); return; }

        if (msg.isSuccess()) {
            int n = appointmentRepository.transition(a.getId(),
                    AppointmentStatus.PENDING, AppointmentStatus.CONFIRMED, null);
            if (n == 0 && AppointmentStatus.FAILED.equals(
                    appointmentRepository.findStatusById(a.getId()))) {
                sendRelease(a);
            }
        } else {
            appointmentRepository.transition(a.getId(),
                    AppointmentStatus.PENDING, AppointmentStatus.REJECTED, msg.getReason());
        }
        projector.syncStatus(a.getId());   // 新增
    }

    // 7. 標記掛號為失敗
    @Transactional
    public void markFailed(Long appointmentId, String reason) {
        appointmentRepository.transition(appointmentId,
                AppointmentStatus.PENDING, AppointmentStatus.FAILED, reason);
        projector.syncStatus(appointmentId);   // 新增
    }
    
    // 8. 依掛號 ID 查詢掛號紀錄
    public Appointment getAppointment(Long id) {
        return appointmentRepository.findById(id)
                .orElseThrow(() -> new RuntimeException("找不到此掛號紀錄"));
    }

    @Value("${appointment.timeout.minutes:5}")
    private long timeoutMinutes;

    // 9. 結果佇列的死信：名額可能已被扣，要標記失敗並釋放
    @Transactional
    public void handleDeadResult(AppointmentResultMessage msg) {
        Appointment a = appointmentRepository.findById(msg.getAppointmentId()).orElse(null);
        if (a == null) return;
        appointmentRepository.transition(a.getId(), AppointmentStatus.PENDING,
                AppointmentStatus.FAILED, "結果處理失敗，請稍後重新掛號");
        if (msg.isSuccess() && AppointmentStatus.FAILED.equals(
                appointmentRepository.findStatusById(a.getId()))) {
            sendRelease(a);
        }
        projector.syncStatus(a.getId());
    }

    // 10. 逾時：PENDING 超過 N 分鐘標為 FAILED
    @Transactional
    public int expirePending() {
        LocalDateTime cutoff = LocalDateTime.now().minusMinutes(timeoutMinutes);
        int count = 0;
        for (Appointment a : appointmentRepository
                .findByStatusAndAppointmentTimeBefore(AppointmentStatus.PENDING, cutoff)) {
            int n = appointmentRepository.transition(a.getId(), AppointmentStatus.PENDING,
                    AppointmentStatus.FAILED, "處理逾時，請稍後重新掛號");
            if (n > 0) {
                projector.syncStatus(a.getId());
                count += n;
            }
        }
        if (count > 0) log.warn("已將 {} 筆逾時的 PENDING 預約標為 FAILED", count);
        return count;
    }

    // 11. 發送釋放名額訊息
    private void sendRelease(Appointment a) {
        try {
            rabbitTemplate.convertAndSend(RabbitConfig.EXCHANGE, RabbitConfig.RELEASE_KEY,
                    new AppointmentReleaseMessage(a.getId(), a.getScheduleId()));
            log.warn("預約 {} 已逾時失敗但名額已被扣，發送釋放訊息", a.getId());
        } catch (AmqpException e) {
            log.error("釋放名額訊息發送失敗，預約 {} 需人工處理: {}", a.getId(), e.getMessage());
        }
    }
}