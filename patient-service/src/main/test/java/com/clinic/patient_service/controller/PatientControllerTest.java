package com.clinic.patient_service.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.clinic.patient_service.entity.Patient;
import com.clinic.patient_service.repository.PatientRepository;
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
class PatientControllerTest {

    @Mock PatientRepository repo;
    @InjectMocks PatientController controller;
    MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.standaloneSetup(controller).build();
    }

    private static Patient patient() {
        Patient p = new Patient();
        p.setId(1L);
        p.setIdNumber("L123456789");
        p.setName("Test");
        p.setPhone("0912345678");
        p.setBirthDate(LocalDate.of(1990, 1, 1));
        p.setGender("M");
        p.setUsername("patient01");
        return p;
    }

    @Test
    void listsAllPatients() throws Exception {
        when(repo.findAll()).thenReturn(List.of(patient()));
        mvc.perform(get("/api/patients"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].idNumber").value("L123456789"))
                .andExpect(jsonPath("$[0].username").value("patient01"));
    }

    @Test
    void createsPatient() throws Exception {
        when(repo.save(any(Patient.class))).thenAnswer(inv -> inv.getArgument(0));
        String json = "{\"idNumber\":\"L223456789\",\"name\":\"Mary\",\"phone\":\"0911111111\","
                + "\"birthDate\":\"1992-02-02\",\"gender\":\"F\",\"username\":\"mary\"}";
        mvc.perform(post("/api/patients").contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.idNumber").value("L223456789"));
        verify(repo).save(any(Patient.class));
    }

    @Test
    void findsByIdNumber() throws Exception {
        when(repo.findByIdNumber("L123456789")).thenReturn(Optional.of(patient()));
        mvc.perform(get("/api/patients/id-number/L123456789"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Test"));
    }

    @Test
    void unknownIdNumberIs404() throws Exception {
        when(repo.findByIdNumber("X000000000")).thenReturn(Optional.empty());
        mvc.perform(get("/api/patients/id-number/X000000000")).andExpect(status().isNotFound());
    }
}