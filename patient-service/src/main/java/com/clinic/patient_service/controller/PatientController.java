package com.clinic.patient_service.controller;

import com.clinic.patient_service.entity.Patient;
import com.clinic.patient_service.repository.PatientRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

@Tag(name = "病患", description = "病患資料管理（僅 STAFF）")
@RestController
@RequestMapping("/api/patients")
public class PatientController {

    @Autowired
    private PatientRepository patientRepository;

    // 1. 查詢所有病人
    @Operation(summary = "查詢所有病患")
    @GetMapping
    public List<Patient> getAllPatients() {
        return patientRepository.findAll();
    }

    // 2. 新增病人資料
    @Operation(summary = "新增病患")
    @PostMapping
    public Patient createPatient(@RequestBody Patient patient) {
        return patientRepository.save(patient);
    }

    // 3. 根據身分證字號查詢病人
    @Operation(summary = "依身分證字號查詢病患")
    @GetMapping("/id-number/{idNumber}")
    public ResponseEntity<Patient> getPatientByIdNumber(@PathVariable String idNumber) {
        return patientRepository.findByIdNumber(idNumber)
                .map(ResponseEntity::ok)
                .orElse(ResponseEntity.notFound().build());
    }

    
}