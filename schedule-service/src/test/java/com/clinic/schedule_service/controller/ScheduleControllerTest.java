package com.clinic.schedule_service.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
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
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ScheduleControllerTest {

    @Mock DoctorScheduleRepository repo;
    @InjectMocks ScheduleController controller;
    MockMvc mvc;

    private static final String BODY = "{\"doctorId\":\"D1\",\"doctorName\":\"Wang\",\"department\":\"IM\","
            + "\"workDate\":\"2026-12-17\",\"shiftType\":\"MORNING\",\"maxPatients\":20}";

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.standaloneSetup(controller).build();
    }

    private static DoctorSchedule schedule() {
        DoctorSchedule d = new DoctorSchedule();
        d.setId(1L);
        d.setDoctorId("D1");
        d.setDoctorName("Wang");
        d.setDepartment("IM");
        d.setWorkDate(LocalDate.of(2026, 12, 17));
        d.setShiftType("MORNING");
        d.setMaxPatients(20);
        d.setAvailableSlots(20);
        return d;
    }

    @Test
    void createsScheduleWhenNoDuplicate() throws Exception {
        when(repo.findByDoctorIdAndDoctorNameAndWorkDateAndShiftType(any(), any(), any(), any()))
                .thenReturn(Optional.empty());
        when(repo.save(any(DoctorSchedule.class))).thenAnswer(inv -> inv.getArgument(0));

        mvc.perform(post("/api/schedules").contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.department").value("IM"));
        verify(repo).save(any(DoctorSchedule.class));
    }

    @Test
    void duplicateScheduleIsRejectedWithoutSaving() throws Exception {
        when(repo.findByDoctorIdAndDoctorNameAndWorkDateAndShiftType(any(), any(), any(), any()))
                .thenReturn(Optional.of(schedule()));

        mvc.perform(post("/api/schedules").contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isBadRequest());
        verify(repo, never()).save(any(DoctorSchedule.class));
    }

    @Test
    void listsSchedulesOfOneDay() throws Exception {
        when(repo.findByWorkDate(LocalDate.of(2026, 12, 17))).thenReturn(List.of(schedule()));
        mvc.perform(get("/api/schedules").param("date", "2026-12-17"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].doctorId").value("D1"));
    }

    @Test
    void invalidDateIsBadRequest() throws Exception {
        mvc.perform(get("/api/schedules").param("date", "not-a-date")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/schedules")).andExpect(status().isBadRequest());
    }

    @Test
    void searchesByDepartmentDoctorAndRange() throws Exception {
        when(repo.findByDepartmentAndDoctorNameAndWorkDateBetween(
                "IM", "Wang", LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 31)))
                .thenReturn(List.of(schedule()));
        mvc.perform(get("/api/schedules/search")
                        .param("doctorName", "Wang").param("department", "IM")
                        .param("startDate", "2026-12-01").param("endDate", "2026-12-31"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].shiftType").value("MORNING"));
    }

    @Test
    void listsDepartmentsFromToday() throws Exception {
        when(repo.findDepartmentsFrom(any(LocalDate.class))).thenReturn(List.of("IM", "SURG"));
        mvc.perform(get("/api/schedules/departments"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[1]").value("SURG"));
    }
}
