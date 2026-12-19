package com.clinic.schedule_service.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import com.clinic.schedule_service.entity.DoctorSchedule;
import com.clinic.schedule_service.repository.DoctorScheduleRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.ResponseEntity;
import org.springframework.format.annotation.DateTimeFormat;

@Tag(name = "排班", description = "門診排班與科別查詢")
@RestController
@RequestMapping("/api/schedules")
public class ScheduleController {

    @Autowired
    private DoctorScheduleRepository doctorscheduleRepository;

    //2次更新
    // 1. 新增排班（含防重複排呆邏輯）
    @Operation(summary = "新增排班（同醫師同日同診別不可重複）")
    @PostMapping
    public ResponseEntity<?> createSchedule(@RequestBody DoctorSchedule schedule) {
        // 檢查該醫生在同日同時段是否已經有排班
        Optional<DoctorSchedule> existingSchedule = doctorscheduleRepository.findByDoctorIdAndDoctorNameAndWorkDateAndShiftType(            
            schedule.getDoctorId(),
            schedule.getDoctorName(), 
            schedule.getWorkDate(), 
            schedule.getShiftType()
        );

        if (existingSchedule.isPresent()) {
            // 如果已存在，回傳 HTTP 400 Bad Request 與中文錯誤訊息
            return ResponseEntity.badRequest().body("錯誤：該醫生在此日期與時段已有排班記錄，不可重複建立！");
        }

        // 若無重複則順利儲存並回傳 HTTP 200 OK 與儲存後的物件
        DoctorSchedule savedSchedule = doctorscheduleRepository.save(schedule);
        return ResponseEntity.ok(savedSchedule);
    }

    // 2. 查詢指定日期的排班
    @Operation(summary = "查詢某日所有排班")
    @GetMapping
    public List<DoctorSchedule> getSchedulesByDate(
            @RequestParam("date")
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return doctorscheduleRepository.findByWorkDate(date);
    }

    // 3. 依據科別與日期範圍搜尋班表（進階查詢）
    @Operation(summary = "依科別、醫師與日期區間查詢")
    @GetMapping("/search")
    public List<DoctorSchedule> searchSchedules(
            @RequestParam("doctorName") String doctorName,
            @RequestParam("department") String department,
            @RequestParam("startDate")
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
            @RequestParam("endDate")
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate) {

        return doctorscheduleRepository.findByDepartmentAndDoctorNameAndWorkDateBetween(
                department, doctorName, startDate, endDate);
    }

    // 4. 列出今天起有排班的科別（給 AI 助理限定科別用）
    @Operation(summary = "列出今天起有排班的科別")
    @GetMapping("/departments")
    public List<String> departments() {
        LocalDate today = LocalDate.now();
        return doctorscheduleRepository.findAll().stream()
                .filter(s -> s.getWorkDate() != null && !s.getWorkDate().isBefore(today))
                .map(DoctorSchedule::getDepartment)
                .filter(java.util.Objects::nonNull)
                .distinct()
                .sorted()
                .toList();
    }
}