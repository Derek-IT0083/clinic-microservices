package com.clinic.appointment_service.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.clinic.appointment_service.dto.DoctorScheduleView;
import com.clinic.appointment_service.dto.PatientView;
import com.clinic.appointment_service.entity.Appointment;
import com.clinic.appointment_service.entity.AppointmentView;
import com.clinic.appointment_service.repository.AppointmentRepository;
import com.clinic.appointment_service.repository.AppointmentViewRepository;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ViewRebuildServiceTest {

    @Mock AppointmentRepository appointmentRepository;
    @Mock AppointmentViewRepository viewRepository;
    @Mock AppointmentProjector projector;
    @Mock RestTemplate rest;
    ViewRebuildService service;

    @BeforeEach
    void setUp() {
        service = new ViewRebuildService(appointmentRepository, viewRepository, projector, rest);
        ReflectionTestUtils.setField(service, "patientUrl", "http://patient");
        ReflectionTestUtils.setField(service, "scheduleUrl", "http://schedule");
    }

    private static Appointment appointment(long id) {
        Appointment a = new Appointment();
        a.setId(id);
        a.setPatientIdNumber("L123456789");
        a.setScheduleId(6L);
        return a;
    }

    @Test
    void fullRebuildFetchesEachPatientAndScheduleOnlyOnce() {
        PatientView p = mock(PatientView.class);
        DoctorScheduleView s = mock(DoctorScheduleView.class);
        when(appointmentRepository.findAll()).thenReturn(List.of(appointment(1), appointment(2)));
        when(rest.getForObject(anyString(), eq(PatientView.class))).thenReturn(p);
        when(rest.getForObject(anyString(), eq(DoctorScheduleView.class))).thenReturn(s);

        assertThat(service.rebuild(true)).isEqualTo(2);

        verify(rest, times(1)).getForObject("http://patient/api/patients/id-number/L123456789", PatientView.class);
        verify(rest, times(1)).getForObject("http://schedule/api/internal/schedules/6", DoctorScheduleView.class);
        verify(projector, times(2)).upsert(any(Appointment.class), eq(p), eq(s));
    }

    @Test
    void partialRebuildCoversMissingAndIncompleteViews() {
        AppointmentView incomplete = new AppointmentView();
        incomplete.setAppointmentId(2L);
        when(appointmentRepository.findWithoutView()).thenReturn(List.of(appointment(1)));
        when(viewRepository.findBySnapshotCompleteFalse()).thenReturn(List.of(incomplete));
        when(appointmentRepository.findAllById(any())).thenReturn(List.of(appointment(1), appointment(2)));

        assertThat(service.rebuild(false)).isEqualTo(2);

        verify(projector, times(2)).upsert(any(Appointment.class), any(), any());
    }

    @Test
    void partialRebuildWithNothingToDoDoesNotQueryAnything() {
        when(appointmentRepository.findWithoutView()).thenReturn(List.of());
        when(viewRepository.findBySnapshotCompleteFalse()).thenReturn(List.of());

        assertThat(service.rebuild(false)).isZero();

        verify(appointmentRepository, never()).findAllById(any());
        verify(projector, never()).upsert(any(), any(), any());
    }

    @Test
    void failedLookupsStillRebuildWhatIsAvailable() {
        when(appointmentRepository.findAll()).thenReturn(List.of(appointment(1)));
        when(rest.getForObject(anyString(), eq(PatientView.class))).thenThrow(new RestClientException("down"));
        when(rest.getForObject(anyString(), eq(DoctorScheduleView.class))).thenThrow(new RestClientException("down"));

        assertThat(service.rebuild(true)).isEqualTo(1);

        verify(projector).upsert(any(Appointment.class), isNull(), isNull());
    }
}