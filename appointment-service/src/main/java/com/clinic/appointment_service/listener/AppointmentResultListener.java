package com.clinic.appointment_service.listener;

import com.clinic.appointment_service.config.RabbitConfig;
import com.clinic.appointment_service.dto.AppointmentRequestMessage;
import com.clinic.appointment_service.dto.AppointmentResultMessage;
import com.clinic.appointment_service.service.AppointmentService;
import lombok.RequiredArgsConstructor;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class AppointmentResultListener {

    private final AppointmentService appointmentService;

    // 接收 schedule-service 回傳的處理結果
    @RabbitListener(queues = RabbitConfig.RESULT_QUEUE)
    public void onResult(AppointmentResultMessage msg) {
        appointmentService.applyResult(msg);
    }

    // schedule-service 重試 3 次仍失敗的請求會進死信佇列，這裡把預約標為 FAILED
    @RabbitListener(queues = RabbitConfig.REQUEST_DLQ)
    public void onRequestDead(AppointmentRequestMessage msg) {
        appointmentService.markFailed(msg.getAppointmentId(), "排班服務處理失敗，請稍後重新掛號");
    }

    @RabbitListener(queues = RabbitConfig.RESULT_DLQ)
    public void onResultDead(AppointmentResultMessage msg) {
        appointmentService.handleDeadResult(msg);
    }
}