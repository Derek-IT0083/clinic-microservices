package com.clinic.appointment_service.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.clinic.appointment_service.config.RabbitConfig;
import com.clinic.appointment_service.dto.AppointmentReleaseMessage;
import com.clinic.appointment_service.dto.AppointmentRequestMessage;
import com.clinic.appointment_service.dto.AppointmentResultMessage;
import com.clinic.appointment_service.dto.DoctorScheduleView;
import com.clinic.appointment_service.dto.PatientView;
import com.clinic.appointment_service.entity.Appointment;
import com.clinic.appointment_service.repository.AppointmentRepository;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.amqp.AmqpException;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class AppointmentServiceTest {

    private static final String PATIENT_URL = "http://patient";
    private static final String SCHEDULE_URL = "http://schedule";

    @Mock AppointmentRepository repo;
    @Mock RestTemplate rest;
    @Mock RabbitTemplate rabbit;
    @Mock AppointmentProjector projector;
    @InjectMocks AppointmentService service;

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(service, "patientUrl", PATIENT_URL);
        ReflectionTestUtils.setField(service, "scheduleUrl", SCHEDULE_URL);
        ReflectionTestUtils.setField(service, "timeoutMinutes", 5L);
        when(repo.save(any(Appointment.class))).thenAnswer(inv -> {
            Appointment a = inv.getArgument(0);
            if (a.getId() == null) {
                a.setId(10L);
            }
            return a;
        });
    }

    private static Appointment appointment(long id, String status) {
        Appointment a = new Appointment();
        a.setId(id);
        a.setPatientIdNumber("L123456789");
        a.setScheduleId(6L);
        a.setStatus(status);
        a.setAppointmentTime(LocalDateTime.now());
        return a;
    }

    private void stubDownstream(int slots) {
        PatientView patient = mock(PatientView.class);
        DoctorScheduleView schedule = mock(DoctorScheduleView.class);
        when(schedule.getAvailableSlots()).thenReturn(slots);
        when(rest.getForObject(anyString(), eq(PatientView.class))).thenReturn(patient);
        when(rest.getForObject(anyString(), eq(DoctorScheduleView.class))).thenReturn(schedule);
        when(repo.existsByPatientIdNumberAndScheduleIdAndStatusIn(anyString(), anyLong(), any())).thenReturn(false);
    }

    // ---- 建立掛號 ----

    @Test
    void createStoresPendingAppointmentAndPublishesRequest() {
        stubDownstream(5);

        Appointment a = service.createAppointment("L123456789", 6L);

        assertThat(a.getStatus()).isEqualTo("PENDING");
        assertThat(a.getScheduleId()).isEqualTo(6L);
        assertThat(a.getAppointmentTime()).isNotNull();
        verify(rest).getForObject(PATIENT_URL + "/api/patients/id-number/L123456789", PatientView.class);
        verify(rest).getForObject(SCHEDULE_URL + "/api/internal/schedules/6", DoctorScheduleView.class);
        verify(projector).upsert(eq(a), any(PatientView.class), any(DoctorScheduleView.class));
        verify(rabbit).convertAndSend(eq(RabbitConfig.EXCHANGE), eq(RabbitConfig.REQUEST_KEY),
                any(AppointmentRequestMessage.class));
    }

    @Test
    void createFailsWhenPatientIsMissing() {
        when(rest.getForObject(anyString(), eq(PatientView.class))).thenReturn(null);
        assertThatThrownBy(() -> service.createAppointment("L123456789", 6L))
                .hasMessageContaining("找不到該病人資料");
        verify(repo, never()).save(any(Appointment.class));
    }

    @Test
    void createFailsWhenPatientServiceAnswers404() {
        when(rest.getForObject(anyString(), eq(PatientView.class))).thenThrow(
                HttpClientErrorException.create(HttpStatus.NOT_FOUND, "nf", HttpHeaders.EMPTY, new byte[0], null));
        assertThatThrownBy(() -> service.createAppointment("L123456789", 6L))
                .hasMessageContaining("找不到該病人資料");
    }

    @Test
    void createFailsWhenPatientServiceIsDown() {
        when(rest.getForObject(anyString(), eq(PatientView.class))).thenThrow(new RestClientException("down"));
        assertThatThrownBy(() -> service.createAppointment("L123456789", 6L))
                .hasMessageContaining("病人服務暫時無法使用");
    }

    @Test
    void createFailsWhenScheduleIsFull() {
        stubDownstream(0);
        assertThatThrownBy(() -> service.createAppointment("L123456789", 6L)).hasMessageContaining("已額滿");
        verify(repo, never()).save(any(Appointment.class));
    }

    @Test
    void createFailsWhenScheduleDoesNotExist() {
        stubDownstream(5);
        when(rest.getForObject(anyString(), eq(DoctorScheduleView.class))).thenThrow(
                HttpClientErrorException.create(HttpStatus.NOT_FOUND, "nf", HttpHeaders.EMPTY, new byte[0], null));
        assertThatThrownBy(() -> service.createAppointment("L123456789", 6L))
                .hasMessageContaining("找不到指定的排班");
    }

    @Test
    void createSkipsPrecheckWhenScheduleServiceIsDown() {
        stubDownstream(5);
        when(rest.getForObject(anyString(), eq(DoctorScheduleView.class))).thenThrow(new RestClientException("down"));

        Appointment a = service.createAppointment("L123456789", 6L);

        assertThat(a.getStatus()).isEqualTo("PENDING");   // 最終仍以排班服務的原子扣名額為準
        verify(projector).upsert(eq(a), any(PatientView.class), isNull());
    }

    @Test
    void createRejectsDuplicateBooking() {
        stubDownstream(5);
        when(repo.existsByPatientIdNumberAndScheduleIdAndStatusIn(anyString(), anyLong(), any())).thenReturn(true);
        assertThatThrownBy(() -> service.createAppointment("L123456789", 6L)).hasMessageContaining("已掛號過");
    }

    @Test
    void createMarksFailedWhenBrokerIsUnavailable() {
        stubDownstream(5);
        doThrow(new AmqpException("down")).when(rabbit)
                .convertAndSend(anyString(), anyString(), any(AppointmentRequestMessage.class));

        assertThatThrownBy(() -> service.createAppointment("L123456789", 6L)).hasMessageContaining("系統忙碌中");

        ArgumentCaptor<Appointment> cap = ArgumentCaptor.forClass(Appointment.class);
        verify(repo, times(2)).save(cap.capture());
        assertThat(cap.getValue().getStatus()).isEqualTo("FAILED");
        assertThat(cap.getValue().getFailReason()).isEqualTo("訊息系統暫時無法使用");
        verify(projector).syncStatus(10L);
    }

    // ---- 查詢 ----

    @Test
    void queriesDelegateToTheRepository() {
        var list = List.of(appointment(1, "PENDING"));
        when(repo.findByPatientIdNumber("L123456789")).thenReturn(list);
        when(repo.findByScheduleId(6L)).thenReturn(list);
        when(repo.findById(1L)).thenReturn(Optional.of(list.get(0)));
        when(repo.findById(2L)).thenReturn(Optional.empty());

        assertThat(service.getAppointmentsByPatient("L123456789")).isSameAs(list);
        assertThat(service.getAppointmentsBySchedule(6L)).isSameAs(list);
        assertThat(service.getAppointment(1L)).isSameAs(list.get(0));
        assertThatThrownBy(() -> service.getAppointment(2L)).hasMessageContaining("找不到此掛號紀錄");
    }

    // ---- 取消 ----

    @Test
    void cancelReleasesTheSlotAndMarksCancelled() {
        when(repo.findById(10L)).thenReturn(Optional.of(appointment(10, "CONFIRMED")));

        assertThat(service.cancelAppointment(10L)).isTrue();

        verify(rest).put(eq(SCHEDULE_URL + "/api/internal/schedules/6/increment"), isNull());
        ArgumentCaptor<Appointment> cap = ArgumentCaptor.forClass(Appointment.class);
        verify(repo).save(cap.capture());
        assertThat(cap.getValue().getStatus()).isEqualTo("CANCELLED");
        verify(projector).syncStatus(10L);
    }

    @Test
    void cancelRejectsUnknownAndAlreadyCancelled() {
        when(repo.findById(1L)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.cancelAppointment(1L)).hasMessageContaining("找不到此掛號紀錄");
        when(repo.findById(2L)).thenReturn(Optional.of(appointment(2, "CANCELLED")));
        assertThatThrownBy(() -> service.cancelAppointment(2L)).hasMessageContaining("已經是取消狀態");
        verify(rest, never()).put(anyString(), any());
    }

    @Test
    void cancelFailsWhenScheduleServiceCannotReleaseTheSlot() {
        when(repo.findById(10L)).thenReturn(Optional.of(appointment(10, "CONFIRMED")));
        doThrow(new RestClientException("boom")).when(rest).put(anyString(), any());
        assertThatThrownBy(() -> service.cancelAppointment(10L)).hasMessageContaining("加回名額失敗");
        verify(repo, never()).save(any(Appointment.class));
    }

    @Disabled("已知問題：取消狀態為 REJECTED／FAILED 的預約時，程式仍會通知排班服務加回名額，"
            + "但那個名額從未被扣除。修正後移除此註解，作為回歸測試")
    @Test
    void cancellingARejectedAppointmentShouldNotReleaseASlot() {
        when(repo.findById(10L)).thenReturn(Optional.of(appointment(10, "REJECTED")));
        service.cancelAppointment(10L);
        verify(rest, never()).put(anyString(), any());
    }

    // ---- 排班服務回傳的結果 ----

    @Test
    void successResultConfirmsThePendingAppointment() {
        when(repo.findById(10L)).thenReturn(Optional.of(appointment(10, "PENDING")));
        when(repo.transition(10L, "PENDING", "CONFIRMED", null)).thenReturn(1);

        service.applyResult(new AppointmentResultMessage(10L, true, null));

        verify(projector).syncStatus(10L);
        verify(rabbit, never()).convertAndSend(anyString(), anyString(), any(AppointmentReleaseMessage.class));
    }

    @Test
    void failureResultRejectsTheAppointmentWithTheReason() {
        when(repo.findById(10L)).thenReturn(Optional.of(appointment(10, "PENDING")));

        service.applyResult(new AppointmentResultMessage(10L, false, "名額已滿"));

        verify(repo).transition(10L, "PENDING", "REJECTED", "名額已滿");
        verify(projector).syncStatus(10L);
    }

    @Test
    void lateSuccessAfterTimeoutReleasesTheDeductedSlot() {
        when(repo.findById(10L)).thenReturn(Optional.of(appointment(10, "FAILED")));
        when(repo.transition(10L, "PENDING", "CONFIRMED", null)).thenReturn(0);
        when(repo.findStatusById(10L)).thenReturn("FAILED");

        service.applyResult(new AppointmentResultMessage(10L, true, null));

        verify(rabbit).convertAndSend(eq(RabbitConfig.EXCHANGE), eq(RabbitConfig.RELEASE_KEY),
                any(AppointmentReleaseMessage.class));
    }

    @Test
    void releaseFailureIsSwallowedForManualFollowUp() {
        when(repo.findById(10L)).thenReturn(Optional.of(appointment(10, "FAILED")));
        when(repo.transition(10L, "PENDING", "CONFIRMED", null)).thenReturn(0);
        when(repo.findStatusById(10L)).thenReturn("FAILED");
        doThrow(new AmqpException("down")).when(rabbit)
                .convertAndSend(anyString(), anyString(), any(AppointmentReleaseMessage.class));

        service.applyResult(new AppointmentResultMessage(10L, true, null));   // 不能丟出例外

        verify(projector).syncStatus(10L);
    }

    @Test
    void resultForUnknownAppointmentIsIgnored() {
        when(repo.findById(99L)).thenReturn(Optional.empty());
        service.applyResult(new AppointmentResultMessage(99L, true, null));
        verify(repo, never()).transition(anyLong(), anyString(), anyString(), any());
    }

    @Test
    void markFailedTransitionsAndSyncs() {
        service.markFailed(10L, "排班服務處理失敗");
        verify(repo).transition(10L, "PENDING", "FAILED", "排班服務處理失敗");
        verify(projector).syncStatus(10L);
    }

    // ---- 死信與逾時 ----

    @Test
    void deadResultMarksFailedAndReleasesOnlyWhenSlotWasTaken() {
        when(repo.findById(10L)).thenReturn(Optional.of(appointment(10, "PENDING")));
        when(repo.findStatusById(10L)).thenReturn("FAILED");

        service.handleDeadResult(new AppointmentResultMessage(10L, true, null));
        verify(rabbit).convertAndSend(eq(RabbitConfig.EXCHANGE), eq(RabbitConfig.RELEASE_KEY),
                any(AppointmentReleaseMessage.class));

        service.handleDeadResult(new AppointmentResultMessage(10L, false, "額滿"));
        verify(rabbit, times(1)).convertAndSend(anyString(), anyString(), any(AppointmentReleaseMessage.class));
        verify(projector, times(2)).syncStatus(10L);
    }

    @Test
    void deadResultForUnknownAppointmentIsIgnored() {
        when(repo.findById(99L)).thenReturn(Optional.empty());
        service.handleDeadResult(new AppointmentResultMessage(99L, true, null));
        verify(projector, never()).syncStatus(anyLong());
    }

    @Test
    void expirePendingFailsOnlyAppointmentsItManagesToTransition() {
        when(repo.findByStatusAndAppointmentTimeBefore(eq("PENDING"), any(LocalDateTime.class)))
                .thenReturn(List.of(appointment(1, "PENDING"), appointment(2, "PENDING")));
        when(repo.transition(eq(1L), anyString(), anyString(), anyString())).thenReturn(1);
        when(repo.transition(eq(2L), anyString(), anyString(), anyString())).thenReturn(0);   // 剛好被別人處理掉了

        assertThat(service.expirePending()).isEqualTo(1);

        verify(projector).syncStatus(1L);
        verify(projector, never()).syncStatus(2L);
    }

    @Test
    void expirePendingWithNothingToDoReturnsZero() {
        when(repo.findByStatusAndAppointmentTimeBefore(anyString(), any(LocalDateTime.class))).thenReturn(List.of());
        assertThat(service.expirePending()).isZero();
    }
}