package com.clinic.appointment_service.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.clinic.appointment_service.entity.AppointmentView;
import com.clinic.appointment_service.repository.AppointmentViewRepository;
import java.util.List;
import org.junit.jupiter.api.Test;

class StaffAppointmentServiceTest {

    private final AppointmentViewRepository repo = mock(AppointmentViewRepository.class);
    private final StaffAppointmentService service = new StaffAppointmentService(repo);

    private static AppointmentView view(boolean complete) {
        AppointmentView v = new AppointmentView();
        v.setAppointmentId(1L);
        v.setStatus("CONFIRMED");
        v.setPatientIdNumber("L123456789");
        v.setScheduleId(6L);
        v.setDepartment("內科");
        v.setWorkDate("2026-12-17");
        v.setShiftType("MORNING");
        if (complete) {
            v.setPatientName("測試病患");
            v.setDoctorId("D1");
            v.setDoctorName("王大明");
        }
        v.setSnapshotComplete(complete);
        return v;
    }

    @Test
    void mapsACompleteSnapshot() {
        when(repo.findByPatientIdNumberOrderByAppointmentIdDesc("L123456789")).thenReturn(List.of(view(true)));

        var result = service.findByPatient("L123456789");

        assertThat(result).hasSize(1);
        assertThat(result.get(0).getPatientName()).isEqualTo("測試病患");
        assertThat(result.get(0).getDoctorName()).isEqualTo("王大明");
        assertThat(result.get(0).isPartial()).isFalse();
    }

    @Test
    void incompleteSnapshotShowsPlaceholderAndPartialFlag() {
        when(repo.findByScheduleIdOrderByAppointmentIdDesc(6L)).thenReturn(List.of(view(false)));

        var v = service.findBySchedule(6L).get(0);

        assertThat(v.getPatientName()).isEqualTo("暫時無法取得");
        assertThat(v.getDoctorName()).isEqualTo("暫時無法取得");
        assertThat(v.isPartial()).isTrue();
        assertThat(v.getDepartment()).isEqualTo("內科");
    }

    @Test
    void findsByDoctorAndDate() {
        when(repo.findByDoctorIdAndWorkDateOrderByAppointmentIdDesc("D1", "2026-12-17")).thenReturn(List.of(view(true)));
        assertThat(service.findByDoctorAndDate("D1", "2026-12-17")).hasSize(1);
    }
}