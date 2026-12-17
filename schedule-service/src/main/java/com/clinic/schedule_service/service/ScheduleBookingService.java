package com.clinic.schedule_service.service;

import org.springframework.stereotype.Service;

import com.clinic.schedule_service.dto.AppointmentReleaseMessage;
import com.clinic.schedule_service.dto.AppointmentRequestMessage;
import com.clinic.schedule_service.dto.AppointmentResultMessage;
import com.clinic.schedule_service.entity.ProcessedAppointment;
import com.clinic.schedule_service.repository.DoctorScheduleRepository;
import com.clinic.schedule_service.repository.ProcessedAppointmentRepository;
import jakarta.transaction.Transactional;
import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class ScheduleBookingService {
    private final DoctorScheduleRepository scheduleRepo;
    private final ProcessedAppointmentRepository processedRepo;

    @Transactional
    public AppointmentResultMessage process(AppointmentRequestMessage msg) {
        var existing = processedRepo.findById(msg.getAppointmentId());
        if (existing.isPresent()) {   // 重複投遞：不再扣名額，直接回覆原結果
            var p = existing.get();
            return new AppointmentResultMessage(p.getAppointmentId(), p.isSuccess(), p.getReason());
        }

        boolean success = false;
        String reason = null;
        if (!scheduleRepo.existsById(msg.getScheduleId())) {
            reason = "找不到指定的排班";
        } else if (scheduleRepo.decrementIfAvailable(msg.getScheduleId()) == 0) {
            reason = "此時段已額滿";
        } else {
            success = true;
        }
        processedRepo.save(new ProcessedAppointment(
                msg.getAppointmentId(), msg.getScheduleId(), success, reason));
        return new AppointmentResultMessage(msg.getAppointmentId(), success, reason);
    }

    @Transactional
    public void release(AppointmentReleaseMessage msg) {
        var p = processedRepo.findById(msg.getAppointmentId()).orElse(null);
        if (p == null || !p.isSuccess() || Boolean.TRUE.equals(p.getReleased())) {
            return;   // 沒扣過名額，或已釋放過：忽略（冪等）
        }
        scheduleRepo.incrementSlot(p.getScheduleId());
        p.setReleased(true);
        processedRepo.save(p);
    }

}
