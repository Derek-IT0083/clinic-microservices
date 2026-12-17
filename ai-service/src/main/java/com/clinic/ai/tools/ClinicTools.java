package com.clinic.ai.tools;

import com.clinic.ai.client.ScheduleClient;
import com.clinic.ai.security.CurrentUser;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

@Component
public class ClinicTools {

    private static final Logger log = LoggerFactory.getLogger(ClinicTools.class);

    public static final String CTX_USER = "user";
    public static final String CTX_PENDING = "pending";

    public record ScheduleBrief(Long scheduleId, String date, String department,
                                String doctor, String shift, Integer remaining) {}

    private final ScheduleClient scheduleClient;
    private final AppointmentSummaryService summaryService;
    private final BookingService bookingService;

    public ClinicTools(ScheduleClient scheduleClient, AppointmentSummaryService summaryService,
                       BookingService bookingService) {
        this.scheduleClient = scheduleClient;
        this.summaryService = summaryService;
        this.bookingService = bookingService;
    }

    @Tool(description = "查詢指定日期與科別的門診時段與剩餘名額。回傳每筆門診的 scheduleId、日期、科別、醫師、診別、剩餘名額。")
    public Object findSchedules(
            @ToolParam(description = "日期，格式 yyyy-MM-dd，例如 2026-12-04") String date,
            @ToolParam(description = "科別名稱，必須是診所現有科別，例如：內科。不指定科別就留空", required = false) String department,
            ToolContext ctx) {
        CurrentUser user = user(ctx);
        log.info("tool findSchedules date={} department={}", date, department);
        LocalDate d;
        try {
            d = LocalDate.parse(date == null ? "" : date.trim());
        } catch (DateTimeParseException e) {
            return "日期格式錯誤，請使用 yyyy-MM-dd，例如 2026-12-04。";
        }
        if (d.isBefore(today())) {
            return "不能查詢過去的日期。";
        }
        try {
            String dept = blankToNull(department);
            if (dept != null) {
                List<String> known = scheduleClient.departments(user.authorization());
                if (!known.contains(dept)) {
                    return "查無此科別。現有科別：" + String.join("、", known);
                }
            }
            var list = scheduleClient.find(d.toString(), dept, user.authorization());
            if (list.isEmpty()) {
                return "該日期沒有符合的門診。";
            }
            return list.stream().limit(20).map(this::brief).toList();
        } catch (RuntimeException e) {
            log.warn("findSchedules failed: {}", e.toString());
            return "查詢門診時發生錯誤，請稍後再試。";
        }
    }

    @Tool(description = "查詢目前登入使用者本人的掛號紀錄。不需要任何參數。回傳的文字就是最終答案，請原樣轉述，不可增減或改寫。")
    public String myAppointments(ToolContext ctx) {
        log.info("tool myAppointments");
        return summaryService.summarize(user(ctx));
    }

    @Tool(description = "為使用者準備掛號。使用者說出想掛的日期與科別時，直接呼叫這個工具，不需要先查詢。這個工具不會完成掛號，只會建立待確認的掛號，使用者必須自己按下畫面上的確認按鈕才會生效。符合的門診有多個時，會回傳清單讓使用者選擇。")
    @SuppressWarnings("unchecked")
    public String prepareBooking(
            @ToolParam(description = "日期，格式 yyyy-MM-dd，例如 2026-12-05") String date,
            @ToolParam(description = "科別名稱，必須是診所現有科別，例如：內科") String department,
            @ToolParam(description = "診別：早診、午診或晚診。使用者沒指定就留空", required = false) String shift,
            @ToolParam(description = "醫師姓名。使用者沒指定就留空", required = false) String doctor,
            ToolContext ctx) {
        CurrentUser user = user(ctx);
        log.info("tool prepareBooking date={} department={} shift={} doctor={}", date, department, shift, doctor);
        LocalDate d;
        try {
            d = LocalDate.parse(date == null ? "" : date.trim());
        } catch (DateTimeParseException e) {
            return "日期格式錯誤，請使用 yyyy-MM-dd，例如 2026-12-05。";
        }
        var r = bookingService.prepare(user, d, blankToNull(department), blankToNull(shift), blankToNull(doctor));
        return switch (r.status()) {
            case CREATED -> {
                ((List<PendingBookingStore.Pending>) ctx.getContext().get(CTX_PENDING)).add(r.pending());
                yield "已建立待確認的掛號：" + r.detail()
                        + "。回覆使用者時，請說已整理好這筆掛號，並請他按下畫面上的「確認掛號」按鈕；不可說已完成掛號。";
            }
            case NO_PATIENT -> "找不到與此帳號對應的病患資料，無法掛號，請洽櫃台。";
            case PAST_DATE -> "不能掛過去的日期。";
            case UNKNOWN_DEPARTMENT -> "查無此科別。現有科別：" + r.detail();
            case NO_SESSION -> "該日期沒有符合且還有名額的門診。";
            case MULTIPLE -> "符合的門診有多個：" + r.detail() + "。請使用者指定診別或醫師，再呼叫一次。";
            case DUPLICATE -> "使用者已經掛過這個時段，不需要重複掛號。";
            case ERROR -> "準備掛號時發生錯誤，請稍後再試。";
        };
    }

    private ScheduleBrief brief(ScheduleClient.ScheduleView s) {
        String name = s.doctorName() == null ? "" : s.doctorName();
        return new ScheduleBrief(s.id(), s.workDate(), s.department(),
                name.length() <= 20 ? name : name.substring(0, 20),
                BookingService.labelOf(s.shiftType()), s.availableSlots());
    }

    private static CurrentUser user(ToolContext ctx) {
        return (CurrentUser) ctx.getContext().get(CTX_USER);
    }

    private static LocalDate today() {
        return LocalDate.now(ZoneId.of("Asia/Taipei"));
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}