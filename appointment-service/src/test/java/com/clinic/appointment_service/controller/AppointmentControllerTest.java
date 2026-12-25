package com.clinic.appointment_service.controller;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.clinic.appointment_service.dto.StaffAppointmentView;
import com.clinic.appointment_service.entity.Appointment;
import com.clinic.appointment_service.exception.GlobalExceptionHandler;
import com.clinic.appointment_service.service.AppointmentService;
import com.clinic.appointment_service.service.StaffAppointmentService;
import com.clinic.appointment_service.service.ViewRebuildService;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class AppointmentControllerTest {

    @Mock AppointmentService appointmentService;
    @Mock StaffAppointmentService staffService;
    @Mock ViewRebuildService rebuildService;
    @InjectMocks AppointmentController controller;
    MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.standaloneSetup(controller).setControllerAdvice(new GlobalExceptionHandler()).build();
    }

    private static Appointment appointment() {
        Appointment a = new Appointment();
        a.setId(10L);
        a.setPatientIdNumber("L123456789");
        a.setScheduleId(2L);
        a.setAppointmentTime(LocalDateTime.of(2026, 12, 17, 10, 0));
        a.setStatus("PENDING");
        return a;
    }

    private static StaffAppointmentView staffView() {
        StaffAppointmentView v = new StaffAppointmentView();
        v.setAppointmentId(1L);
        v.setStatus("CONFIRMED");
        return v;
    }

    @Test
    void createReturns202AndTheAppointment() throws Exception {
        when(appointmentService.createAppointment("L123456789", 2L)).thenReturn(appointment());
        mvc.perform(post("/api/appointments").param("idNumber", "L123456789").param("scheduleId", "2"))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.data.id").value(10))
                .andExpect(jsonPath("$.data.status").value("PENDING"));
    }

    @Test
    void businessErrorsBecome400WithTheMessage() throws Exception {
        when(appointmentService.createAppointment("L123456789", 2L)).thenThrow(new RuntimeException("full"));
        mvc.perform(post("/api/appointments").param("idNumber", "L123456789").param("scheduleId", "2"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message").value("full"));
    }

    @Test
    void readsOneAppointment() throws Exception {
        when(appointmentService.getAppointment(10L)).thenReturn(appointment());
        mvc.perform(get("/api/appointments/10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.patientIdNumber").value("L123456789"));
        when(appointmentService.getAppointment(11L)).thenThrow(new RuntimeException("missing"));
        mvc.perform(get("/api/appointments/11")).andExpect(status().isBadRequest());
    }

    @Test
    void listsByPatientAndBySchedule() throws Exception {
        when(appointmentService.getAppointmentsByPatient("L123456789")).thenReturn(List.of(appointment()));
        when(appointmentService.getAppointmentsBySchedule(2L)).thenReturn(List.of(appointment()));
        mvc.perform(get("/api/appointments/patient/L123456789"))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].id").value(10));
        mvc.perform(get("/api/appointments/schedule/2"))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].scheduleId").value(2));
    }

    @Test
    void cancelDelegatesToTheService() throws Exception {
        mvc.perform(put("/api/appointments/10/cancel")).andExpect(status().isOk());
        verify(appointmentService).cancelAppointment(10L);
    }

    @Test
    void staffQueryPicksTheRightLookup() throws Exception {
        when(staffService.findByPatient("L123456789")).thenReturn(List.of(staffView()));
        when(staffService.findBySchedule(4L)).thenReturn(List.of(staffView()));
        when(staffService.findByDoctorAndDate("D1", "2026-12-17")).thenReturn(List.of(staffView()));

        mvc.perform(get("/api/appointments/staff").param("patientIdNumber", "L123456789"))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].appointmentId").value(1));
        mvc.perform(get("/api/appointments/staff").param("scheduleId", "4")).andExpect(status().isOk());
        mvc.perform(get("/api/appointments/staff").param("doctorId", "D1").param("date", "2026-12-17"))
                .andExpect(status().isOk());
        mvc.perform(get("/api/appointments/staff")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/appointments/staff").param("doctorId", "D1")).andExpect(status().isBadRequest());
    }

    @Test
    void rebuildDefaultsToAFullRebuild() throws Exception {
        when(rebuildService.rebuild(true)).thenReturn(3);
        mvc.perform(post("/api/appointments/staff/rebuild")).andExpect(status().isOk());
        verify(rebuildService).rebuild(true);
        mvc.perform(post("/api/appointments/staff/rebuild").param("all", "false")).andExpect(status().isOk());
        verify(rebuildService).rebuild(false);
    }
}