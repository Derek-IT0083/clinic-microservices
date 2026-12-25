package com.clinic.schedule_service.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.clinic.schedule_service.entity.DoctorSchedule;
import com.clinic.schedule_service.repository.DoctorScheduleRepository;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ScheduleInternalControllerTest {

    @Mock DoctorScheduleRepository repo;
    @InjectMocks ScheduleInternalController controller;
    MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.standaloneSetup(controller).build();
    }

    private static DoctorSchedule schedule(long id, int slots) {
        DoctorSchedule d = new DoctorSchedule();
        d.setId(id);
        d.setDoctorId("D1");
        d.setDepartment("IM");
        d.setMaxPatients(20);
        d.setAvailableSlots(slots);
        return d;
    }

    @Test
    void readsOneSchedule() throws Exception {
        when(repo.findById(6L)).thenReturn(Optional.of(schedule(6, 19)));
        mvc.perform(get("/api/internal/schedules/6"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.availableSlots").value(19));
        when(repo.findById(7L)).thenReturn(Optional.empty());
        mvc.perform(get("/api/internal/schedules/7")).andExpect(status().isNotFound());
    }

    @Test
    void decrementTakesOneSlot() throws Exception {
        DoctorSchedule s = schedule(6, 5);
        when(repo.findById(6L)).thenReturn(Optional.of(s));
        mvc.perform(put("/api/internal/schedules/6/decrement")).andExpect(status().isOk());
        ArgumentCaptor<DoctorSchedule> cap = ArgumentCaptor.forClass(DoctorSchedule.class);
        verify(repo).save(cap.capture());
        assertThat(cap.getValue().getAvailableSlots()).isEqualTo(4);
    }

    @Test
    void decrementRejectsFullAndMissingSchedules() throws Exception {
        when(repo.findById(6L)).thenReturn(Optional.of(schedule(6, 0)));
        mvc.perform(put("/api/internal/schedules/6/decrement")).andExpect(status().isBadRequest());
        when(repo.findById(7L)).thenReturn(Optional.empty());
        mvc.perform(put("/api/internal/schedules/7/decrement")).andExpect(status().isBadRequest());
        verify(repo, never()).save(any(DoctorSchedule.class));
    }

    @Test
    void incrementGivesOneSlotBack() throws Exception {
        DoctorSchedule s = schedule(6, 5);
        when(repo.findById(6L)).thenReturn(Optional.of(s));
        mvc.perform(put("/api/internal/schedules/6/increment")).andExpect(status().isOk());
        assertThat(s.getAvailableSlots()).isEqualTo(6);

        when(repo.findById(7L)).thenReturn(Optional.empty());
        mvc.perform(put("/api/internal/schedules/7/increment")).andExpect(status().isBadRequest());
    }

    @Test
    void listsByDoctorAndDate() throws Exception {
        when(repo.findByDoctorIdAndWorkDate("D1", LocalDate.of(2026, 12, 17)))
                .thenReturn(List.of(schedule(6, 5)));
        mvc.perform(get("/api/internal/schedules").param("doctorId", "D1").param("date", "2026-12-17"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(6));
    }
}
