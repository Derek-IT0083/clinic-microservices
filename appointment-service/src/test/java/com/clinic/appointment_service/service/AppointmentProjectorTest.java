package com.clinic.appointment_service.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.clinic.appointment_service.dto.DoctorScheduleView;
import com.clinic.appointment_service.dto.PatientView;
import com.clinic.appointment_service.entity.Appointment;
import com.clinic.appointment_service.entity.AppointmentView;
import com.clinic.appointment_service.repository.AppointmentRepository;
import com.clinic.appointment_service.repository.AppointmentViewRepository;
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
class AppointmentProjectorTest {

    @Mock AppointmentRepository appointmentRepository;
    @Mock AppointmentViewRepository viewRepository;
    AppointmentProjector projector;

    @BeforeEach
    void setUp() {
        projector = new AppointmentProjector(appointmentRepository, viewRepository);
        when(viewRepository.findById(10L)).thenReturn(Optional.empty());
    }

    private static Appointment appointment(String status, String reason) {
        Appointment a = new Appointment();
        a.setId(10L);
        a.setPatientIdNumber("L123456789");
        a.setScheduleId(6L);
        a.setStatus(status);
        a.setFailReason(reason);
        return a;
    }

    private AppointmentView savedView() {
        ArgumentCaptor<AppointmentView> cap = ArgumentCaptor.forClass(AppointmentView.class);
        verify(viewRepository).save(cap.capture());
        return cap.getValue();
    }

    @Test
    void upsertCopiesPatientAndScheduleSnapshot() {
        PatientView p = mock(PatientView.class);
        when(p.getName()).thenReturn("測試病患");
        DoctorScheduleView s = mock(DoctorScheduleView.class);
        when(s.getDoctorId()).thenReturn("D1");
        when(s.getDoctorName()).thenReturn("王大明");
        when(s.getDepartment()).thenReturn("內科");
        when(s.getWorkDate()).thenReturn("2026-12-17");
        when(s.getShiftType()).thenReturn("MORNING");
        when(s.getStartTime()).thenReturn("08:00");
        when(s.getEndTime()).thenReturn("12:00");

        projector.upsert(appointment("PENDING", null), p, s);

        AppointmentView v = savedView();
        assertThat(v.getAppointmentId()).isEqualTo(10L);
        assertThat(v.getPatientName()).isEqualTo("測試病患");
        assertThat(v.getDoctorName()).isEqualTo("王大明");
        assertThat(v.getWorkDate()).isEqualTo("2026-12-17");
        assertThat(v.getStatus()).isEqualTo("PENDING");
        assertThat(v.isSnapshotComplete()).isTrue();
        assertThat(v.getUpdatedAt()).isNotNull();
    }

    @Test
    void upsertWithoutDownstreamDataMarksSnapshotIncomplete() {
        projector.upsert(appointment("PENDING", null), null, null);
        assertThat(savedView().isSnapshotComplete()).isFalse();
    }

    @Test
    void upsertKeepsExistingSnapshotWhenDownstreamDataIsMissing() {
        AppointmentView existing = new AppointmentView();
        existing.setAppointmentId(10L);
        existing.setPatientName("舊名字");
        existing.setDoctorId("D9");
        when(viewRepository.findById(10L)).thenReturn(Optional.of(existing));

        projector.upsert(appointment("CONFIRMED", null), null, null);

        AppointmentView v = savedView();
        assertThat(v.getPatientName()).isEqualTo("舊名字");
        assertThat(v.isSnapshotComplete()).isTrue();
        assertThat(v.getStatus()).isEqualTo("CONFIRMED");
    }

    @Test
    void readSideFailureNeverBreaksBooking() {
        when(viewRepository.save(any(AppointmentView.class))).thenThrow(new RuntimeException("db down"));
        assertThatCode(() -> projector.upsert(appointment("PENDING", null), null, null)).doesNotThrowAnyException();
    }

    @Test
    void syncStatusCopiesStatusAndReason() {
        when(appointmentRepository.findById(10L)).thenReturn(Optional.of(appointment("REJECTED", "名額已滿")));
        AppointmentView existing = new AppointmentView();
        existing.setAppointmentId(10L);
        when(viewRepository.findById(10L)).thenReturn(Optional.of(existing));

        projector.syncStatus(10L);

        AppointmentView v = savedView();
        assertThat(v.getStatus()).isEqualTo("REJECTED");
        assertThat(v.getFailReason()).isEqualTo("名額已滿");
    }

    @Test
    void syncStatusSkipsMissingAppointmentOrView() {
        when(appointmentRepository.findById(1L)).thenReturn(Optional.empty());
        projector.syncStatus(1L);
        when(appointmentRepository.findById(10L)).thenReturn(Optional.of(appointment("PENDING", null)));
        projector.syncStatus(10L);   // 沒有讀取資料：等修復排程補
        verify(viewRepository, never()).save(any(AppointmentView.class));
    }

    @Test
    void syncStatusSwallowsFailures() {
        when(appointmentRepository.findById(10L)).thenThrow(new RuntimeException("db down"));
        assertThatCode(() -> projector.syncStatus(10L)).doesNotThrowAnyException();
    }
}