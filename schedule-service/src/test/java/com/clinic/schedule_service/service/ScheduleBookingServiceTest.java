package com.clinic.schedule_service.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.clinic.schedule_service.dto.AppointmentReleaseMessage;
import com.clinic.schedule_service.dto.AppointmentRequestMessage;
import com.clinic.schedule_service.entity.ProcessedAppointment;
import com.clinic.schedule_service.repository.DoctorScheduleRepository;
import com.clinic.schedule_service.repository.ProcessedAppointmentRepository;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ScheduleBookingServiceTest {

    @Mock DoctorScheduleRepository scheduleRepo;
    @Mock ProcessedAppointmentRepository processedRepo;
    ScheduleBookingService service;

    private final AppointmentRequestMessage request = new AppointmentRequestMessage(1L, 6L);

    @BeforeEach
    void setUp() {
        service = new ScheduleBookingService(scheduleRepo, processedRepo);
        when(processedRepo.findById(1L)).thenReturn(Optional.empty());
    }

    private ProcessedAppointment savedRecord() {
        ArgumentCaptor<ProcessedAppointment> cap = ArgumentCaptor.forClass(ProcessedAppointment.class);
        verify(processedRepo).save(cap.capture());
        return cap.getValue();
    }

    @Test
    void successfulBookingDecrementsOnceAndRecordsIt() {
        when(scheduleRepo.existsById(6L)).thenReturn(true);
        when(scheduleRepo.decrementIfAvailable(6L)).thenReturn(1);

        var result = service.process(request);

        assertThat(result.isSuccess()).isTrue();
        assertThat(result.getReason()).isNull();
        var saved = savedRecord();
        assertThat(saved.isSuccess()).isTrue();
        assertThat(saved.getAppointmentId()).isEqualTo(1L);
        assertThat(saved.getScheduleId()).isEqualTo(6L);
    }

    @Test
    void fullScheduleIsRejected() {
        when(scheduleRepo.existsById(6L)).thenReturn(true);
        when(scheduleRepo.decrementIfAvailable(6L)).thenReturn(0);

        var result = service.process(request);

        assertThat(result.isSuccess()).isFalse();
        assertThat(result.getReason()).isEqualTo("此時段已額滿");
        assertThat(savedRecord().isSuccess()).isFalse();
    }

    @Test
    void missingScheduleIsRejectedWithoutDecrement() {
        when(scheduleRepo.existsById(6L)).thenReturn(false);

        var result = service.process(request);

        assertThat(result.isSuccess()).isFalse();
        assertThat(result.getReason()).isEqualTo("找不到指定的排班");
        verify(scheduleRepo, never()).decrementIfAvailable(any());
    }

    @Test
    void duplicateDeliveryReturnsOriginalResultWithoutDecrementing() {
        when(processedRepo.findById(1L))
                .thenReturn(Optional.of(new ProcessedAppointment(1L, 6L, true, null)));

        var result = service.process(request);

        assertThat(result.isSuccess()).isTrue();
        assertThat(result.getAppointmentId()).isEqualTo(1L);
        verify(scheduleRepo, never()).decrementIfAvailable(any());
        verify(processedRepo, never()).save(any());
    }

    @Test
    void releaseGivesTheSlotBackOnlyOnce() {
        var record = new ProcessedAppointment(1L, 6L, true, null);
        when(processedRepo.findById(1L)).thenReturn(Optional.of(record));

        service.release(new AppointmentReleaseMessage(1L, 6L));

        verify(scheduleRepo).incrementSlot(6L);
        assertThat(record.getReleased()).isTrue();
        verify(processedRepo).save(record);

        service.release(new AppointmentReleaseMessage(1L, 6L));   // 第二次：已釋放，忽略
        verify(scheduleRepo).incrementSlot(6L);                    // 仍然只有一次
    }

    @Test
    void releaseIgnoresUnknownAndNeverDeductedBookings() {
        service.release(new AppointmentReleaseMessage(1L, 6L));    // 沒有處理紀錄
        when(processedRepo.findById(2L))
                .thenReturn(Optional.of(new ProcessedAppointment(2L, 6L, false, "此時段已額滿")));
        service.release(new AppointmentReleaseMessage(2L, 6L));    // 當初就沒有扣到名額
        verify(scheduleRepo, never()).incrementSlot(any());
    }
}