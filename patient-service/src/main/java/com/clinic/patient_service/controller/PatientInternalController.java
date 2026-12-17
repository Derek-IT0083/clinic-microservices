package com.clinic.patient_service.controller;

import com.clinic.patient_service.repository.PatientRepository;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/internal/patients")
public class PatientInternalController {

    @Autowired
    private PatientRepository patientRepository;

    // 依 Keycloak 帳號查身分證號，只回傳必要欄位
    @GetMapping("/by-username/{username}")
    public ResponseEntity<Map<String, String>> byUsername(@PathVariable String username) {
        return patientRepository.findByUsername(username)
                .map(p -> ResponseEntity.ok(Map.of("idNumber", p.getIdNumber())))
                .orElse(ResponseEntity.notFound().build());
    }
}