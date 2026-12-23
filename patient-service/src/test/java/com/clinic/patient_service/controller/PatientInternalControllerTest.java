package com.clinic.patient_service.controller;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.clinic.patient_service.entity.Patient;
import com.clinic.patient_service.repository.PatientRepository;
import java.util.Optional;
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
class PatientInternalControllerTest {

    @Mock PatientRepository repo;
    @InjectMocks PatientInternalController controller;
    MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.standaloneSetup(controller).build();
    }

    @Test
    void returnsOnlyTheIdNumber() throws Exception {
        Patient p = new Patient();
        p.setIdNumber("L123456789");
        p.setName("Secret Name");
        p.setUsername("patient01");
        when(repo.findByUsername("patient01")).thenReturn(Optional.of(p));
        mvc.perform(get("/api/internal/patients/by-username/patient01"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.idNumber").value("L123456789"))
                .andExpect(jsonPath("$.name").doesNotExist());   // 只回傳必要欄位
    }

    @Test
    void unknownUsernameIs404() throws Exception {
        when(repo.findByUsername("nobody")).thenReturn(Optional.empty());
        mvc.perform(get("/api/internal/patients/by-username/nobody")).andExpect(status().isNotFound());
    }
}