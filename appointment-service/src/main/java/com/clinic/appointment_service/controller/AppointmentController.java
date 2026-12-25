package com.clinic.appointment_service.controller;

import com.clinic.appointment_service.dto.ApiResponse;
import com.clinic.appointment_service.dto.StaffAppointmentView;
import com.clinic.appointment_service.entity.Appointment;
import com.clinic.appointment_service.service.AppointmentService;
import com.clinic.appointment_service.service.StaffAppointmentService;
import com.clinic.appointment_service.service.ViewRebuildService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

import java.util.List;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;


@Tag(name = "掛號", description = "病患掛號建立、查詢、取消與員工管理")
@RestController
@RequestMapping("/api/appointments")
public class AppointmentController {

    @Autowired
    private AppointmentService appointmentService;

    @Autowired
    private StaffAppointmentService staffService;

    @Autowired 
    private ViewRebuildService rebuildService;

    // 1. 建立掛號 ：改回 202 Accepted（已受理、處理中）
    // POST http://localhost:8091/api/appointments?idNumber=C123456789&scheduleId=2
    @Operation(summary = "建立掛號（非同步處理，回 202）")
    @PostMapping
    public ResponseEntity<ApiResponse<Appointment>> createAppointment(
            @RequestParam String idNumber,
            @RequestParam Long scheduleId) {
        Appointment appointment = appointmentService.createAppointment(idNumber, scheduleId);
        return ResponseEntity.status(HttpStatus.ACCEPTED)
                .body(ApiResponse.success("掛號申請已受理，處理中", appointment));
    }

    // 2. 單筆查詢（新增）：病患用來查看掛號結果
    // GET http://localhost:8091/api/appointments/1
    @Operation(summary = "查詢單筆掛號")
    @GetMapping("/{id}")
    public ResponseEntity<Appointment> getAppointment(@PathVariable Long id) {
        return ResponseEntity.ok(appointmentService.getAppointment(id));
    }

    // 3.  查詢某病人的所有掛號紀錄
    // GET http://localhost:8091/api/appointments/patient/A123456789
    @Operation(summary = "查詢某病患的掛號紀錄")
    @GetMapping("/patient/{idNumber}")
    public ResponseEntity<List<Appointment>> getAppointmentsByPatient(@PathVariable String idNumber) {
        return ResponseEntity.ok(appointmentService.getAppointmentsByPatient(idNumber));
    }

     // 4. 查詢某診次（排班）的所有掛號紀錄
    // GET http://localhost:8091/api/appointments/schedule/1
    @Operation(summary = "查詢某診次的掛號紀錄")
    @GetMapping("/schedule/{scheduleId}")
    public ResponseEntity<List<Appointment>> getAppointmentsBySchedule(@PathVariable Long scheduleId) {
        return ResponseEntity.ok(appointmentService.getAppointmentsBySchedule(scheduleId));
    }

    // 5. 取消掛號
    // 例如: PUT http://localhost:8091/api/appointments/1/cancel
    @Operation(summary = "取消掛號並釋出名額")
    @PutMapping("/{id}/cancel")
    public ResponseEntity<ApiResponse<Void>> cancelAppointment(@PathVariable Long id) {
        appointmentService.cancelAppointment(id);
        return ResponseEntity.ok(ApiResponse.success("掛號取消成功，名額已釋放", null));
    }
    
    // 6. 員工查詢:依病患 或 依排班
    // GET /api/appointments/staff?patientIdNumber=A123456789
    // GET /api/appointments/staff?scheduleId=4
    @Operation(summary = "員工查詢（依病患、診次或醫師與日期）")
    @GetMapping("/staff")
    public ResponseEntity<List<StaffAppointmentView>> staffQuery(
            @RequestParam(required = false) String patientIdNumber,
            @RequestParam(required = false) Long scheduleId,
            @RequestParam(required = false) String doctorId,
            @RequestParam(required = false) String date) {
        if (patientIdNumber != null) {
            return ResponseEntity.ok(staffService.findByPatient(patientIdNumber));
        }
        if (scheduleId != null) {
            return ResponseEntity.ok(staffService.findBySchedule(scheduleId));
        }
        if (doctorId != null && date != null) {
            return ResponseEntity.ok(staffService.findByDoctorAndDate(doctorId, date));
        }
        return ResponseEntity.badRequest().build();
    }

    // 7. 全部重建讀取資料（病患改名、排班異動後使用）
    // POST /api/appointments/staff/rebuild
    @Operation(summary = "重建員工查詢用的讀取資料")
    @PostMapping("/staff/rebuild")
    public ResponseEntity<String> rebuildViews(@RequestParam(defaultValue = "true") boolean all) {
        int n = rebuildService.rebuild(all);
        return ResponseEntity.ok("已重建 " + n + " 筆");
    }
}