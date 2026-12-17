package com.clinic.schedule_service.repository;

import com.clinic.schedule_service.entity.DoctorSchedule;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface DoctorScheduleRepository extends JpaRepository<DoctorSchedule, Long> {
    // 依據日期查詢當天的所有排班
    // List<DoctorSchedule> findByWorkDate(LocalDate workDate);
    //2次更新
    // 1. 依據日期查詢班表
    List<DoctorSchedule> findByWorkDate(LocalDate workDate);

    // 2. 依據科別與日期區間查詢（常用於前端掛號頁面篩選）
    List<DoctorSchedule> findByDepartmentAndDoctorNameAndWorkDateBetween(String department, String doctorName, LocalDate startDate, LocalDate endDate);

    // 3. 用於檢查重複排班：查詢特定醫生、特定日期與特定時段是否已有班
    Optional<DoctorSchedule> findByDoctorIdAndDoctorNameAndWorkDateAndShiftType(String doctorId, String doctorName, LocalDate workDate, String shiftType);

    // 4. 查詢特定醫生在特定日期的所有班表
    List<DoctorSchedule> findByDoctorIdAndWorkDate(String doctorId, LocalDate workDate);

    @Modifying // 標註此方法會修改資料庫
    @Query("update DoctorSchedule s set s.availableSlots = s.availableSlots - 1 " +
       "where s.id = :id and s.availableSlots > 0")
       int decrementIfAvailable(@Param("id") Long id);

    @Modifying
    @Query("update DoctorSchedule s set s.availableSlots = s.availableSlots + 1 " +
           "where s.id = :id and s.availableSlots < s.maxPatients")
    int incrementSlot(@Param("id") Long id);

    // 5. 今天起有排班的科別（給 AI 助理限定科別用）
    @Query("select distinct s.department from DoctorSchedule s " +
           "where s.workDate >= :from and s.department is not null " +
           "order by s.department")
    List<String> findDepartmentsFrom(@Param("from") LocalDate from);
}