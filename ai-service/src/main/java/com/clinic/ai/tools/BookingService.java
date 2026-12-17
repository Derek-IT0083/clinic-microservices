package com.clinic.ai.tools;

import com.clinic.ai.client.AppointmentClient;
import com.clinic.ai.client.IdentityService;
import com.clinic.ai.client.ScheduleClient;
import com.clinic.ai.security.CurrentUser;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/** 準備掛號（建立待確認紀錄）。工具與程式流程共用，不含任何模型文字。 */
@Service
public class BookingService {

    private static final Logger log = LoggerFactory.getLogger(BookingService.class);

    public enum Status { CREATED, NO_PATIENT, PAST_DATE, UNKNOWN_DEPARTMENT, NO_SESSION, MULTIPLE, DUPLICATE, ERROR }

    /** detail：CREATED 是摘要；UNKNOWN_DEPARTMENT 是現有科別；MULTIPLE 是可選的門診 */
    public record Result(Status status, String detail, PendingBookingStore.Pending pending) {
        static Result of(Status status) { return new Result(status, "", null); }
        static Result of(Status status, String detail) { return new Result(status, detail, null); }
    }

    private final ScheduleClient scheduleClient;
    private final AppointmentClient appointmentClient;
    private final IdentityService identity;
    private final PendingBookingStore pendingStore;

    public BookingService(ScheduleClient scheduleClient, AppointmentClient appointmentClient,
                          IdentityService identity, PendingBookingStore pendingStore) {
        this.scheduleClient = scheduleClient;
        this.appointmentClient = appointmentClient;
        this.identity = identity;
        this.pendingStore = pendingStore;
    }

    public Result prepare(CurrentUser user, LocalDate date, String department, String shiftLabel, String doctor) {
        if (date.isBefore(LocalDate.now(ZoneId.of("Asia/Taipei")))) {
            return Result.of(Status.PAST_DATE);
        }
        try {
            Optional<String> idNumber = identity.idNumberOf(user);
            if (idNumber.isEmpty()) {
                return Result.of(Status.NO_PATIENT);
            }
            List<String> known = scheduleClient.departments(user.authorization());
            if (department == null || !known.contains(department)) {
                return Result.of(Status.UNKNOWN_DEPARTMENT, String.join("、", known));
            }
            String code = shiftCode(shiftLabel);
            var candidates = scheduleClient.find(date.toString(), department, user.authorization()).stream()
                    .filter(c -> c.availableSlots() != null && c.availableSlots() > 0)
                    .filter(c -> code == null || code.equals(c.shiftType()))
                    .filter(c -> doctor == null || (c.doctorName() != null && c.doctorName().contains(doctor)))
                    .toList();
            if (candidates.isEmpty()) {
                return Result.of(Status.NO_SESSION);
            }
            if (candidates.size() > 1) {
                String options = candidates.stream()
                        .map(c -> labelOf(c.shiftType()) + " " + clip(c.doctorName(), 20) + " 醫師")
                        .collect(Collectors.joining("；"));
                return Result.of(Status.MULTIPLE, options);
            }
            var target = candidates.get(0);
            var mine = appointmentClient.byPatient(idNumber.get(), user.authorization());
            boolean duplicated = mine != null && mine.stream().anyMatch(a ->
                    target.id().equals(a.scheduleId())
                            && ("PENDING".equals(a.status()) || "CONFIRMED".equals(a.status())));
            if (duplicated) {
                return Result.of(Status.DUPLICATE);
            }
            // 摘要由伺服器依查到的資料產生
            String summary = "%s %s %s %s 醫師（剩餘 %d 名）".formatted(
                    target.workDate(), labelOf(target.shiftType()), target.department(),
                    clip(target.doctorName(), 20), target.availableSlots());
            var pending = pendingStore.create(user.id(), target.id(), summary);
            return new Result(Status.CREATED, summary, pending);
        } catch (RuntimeException e) {
            log.warn("prepare booking failed: {}", e.toString());
            return Result.of(Status.ERROR);
        }
    }

    public static String labelOf(String code) {
        if (code == null) return "";
        return switch (code) {
            case "MORNING" -> "早診";
            case "AFTERNOON" -> "午診";
            case "EVENING" -> "晚診";
            default -> code;
        };
    }

    private static String shiftCode(String label) {
        if (label == null) return null;
        return switch (label) {
            case "早診" -> "MORNING";
            case "午診" -> "AFTERNOON";
            case "晚診" -> "EVENING";
            default -> label.toUpperCase();
        };
    }

    private static String clip(String s, int max) {
        if (s == null) return "";
        return s.length() <= max ? s : s.substring(0, max);
    }
}