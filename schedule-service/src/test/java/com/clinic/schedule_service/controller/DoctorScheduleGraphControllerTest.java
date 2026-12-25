package com.clinic.schedule_service.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.clinic.schedule_service.entity.DoctorSchedule;
import com.clinic.schedule_service.repository.DoctorScheduleRepository;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class DoctorScheduleGraphControllerTest {

    @Mock DoctorScheduleRepository repo;
    @InjectMocks DoctorScheduleGraphController controller;

    @Test
    void searchParsesDatesAndDelegates() {
        var expected = List.of(new DoctorSchedule());
        when(repo.findByDepartmentAndDoctorNameAndWorkDateBetween(
                "IM", "Wang", LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 31))).thenReturn(expected);
        assertThat(controller.searchDoctorSchedules("IM", "Wang", "2026-12-01", "2026-12-31")).isSameAs(expected);
    }

    @Test
    void createMapsEveryArgument() {
        when(repo.save(any(DoctorSchedule.class))).thenAnswer(inv -> inv.getArgument(0));
        DoctorSchedule s = controller.createSchedule("D1", "IM", "Wang", "2026-12-17", "MORNING",
                "08:00", "12:00", 20);
        assertThat(s.getDoctorId()).isEqualTo("D1");
        assertThat(s.getDepartment()).isEqualTo("IM");
        assertThat(s.getWorkDate()).isEqualTo(LocalDate.of(2026, 12, 17));
        assertThat(s.getStartTime()).isEqualTo(LocalTime.of(8, 0));
        assertThat(s.getEndTime()).isEqualTo(LocalTime.of(12, 0));
        assertThat(s.getMaxPatients()).isEqualTo(20);
    }

    @Test
    void updateChangesTheExistingSchedule() {
        DoctorSchedule existing = new DoctorSchedule();
        existing.setId(3L);
        when(repo.findById(3L)).thenReturn(Optional.of(existing));
        when(repo.save(any(DoctorSchedule.class))).thenAnswer(inv -> inv.getArgument(0));

        DoctorSchedule s = controller.updateSchedule(3L, "D2", "SURG", "Lee", "2026-12-18", "AFTERNOON",
                "13:00", "17:00", 15);

        assertThat(s).isSameAs(existing);
        assertThat(s.getDepartment()).isEqualTo("SURG");
        assertThat(s.getShiftType()).isEqualTo("AFTERNOON");
        assertThat(s.getMaxPatients()).isEqualTo(15);
    }

    @Test
    void updateOfMissingScheduleFails() {
        when(repo.findById(9L)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> controller.updateSchedule(9L, "D", "IM", "x", "2026-12-18", "MORNING",
                "08:00", "12:00", 1)).isInstanceOf(RuntimeException.class).hasMessageContaining("9");
        verify(repo, never()).save(any(DoctorSchedule.class));
    }

    @Test
    void deleteReportsWhetherSomethingWasDeleted() {
        when(repo.existsById(1L)).thenReturn(true);
        when(repo.existsById(2L)).thenReturn(false);
        assertThat(controller.deleteSchedule(1L)).isTrue();
        verify(repo).deleteById(1L);
        assertThat(controller.deleteSchedule(2L)).isFalse();
        verify(repo, never()).deleteById(2L);
    }
}
