package com.clinic.ai.tools;

import com.clinic.ai.client.AppointmentClient;
import com.clinic.ai.client.IdentityService;
import com.clinic.ai.client.ScheduleClient;
import com.clinic.ai.security.CurrentUser;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/** 由程式直接組出「我的掛號紀錄」文字，不經過模型，避免模型轉述出錯。 */
@Service
public class AppointmentSummaryService {

    private static final Logger log = LoggerFactory.getLogger(AppointmentSummaryService.class);

    private final IdentityService identity;
    private final AppointmentClient appointmentClient;
    private final ScheduleClient scheduleClient;

    public AppointmentSummaryService(IdentityService identity, AppointmentClient appointmentClient,
                                     ScheduleClient scheduleClient) {
        this.identity = identity;
        this.appointmentClient = appointmentClient;
        this.scheduleClient = scheduleClient;
    }

    public String summarize(CurrentUser user) {
        try {
            Optional<String> idNumber = identity.idNumberOf(user);
            if (idNumber.isEmpty()) {
                return "找不到與此帳號對應的病患資料，請洽櫃台。";
            }
            List<AppointmentClient.AppointmentView> list =
                    appointmentClient.byPatient(idNumber.get(), user.authorization());
            if (list == null || list.isEmpty()) {
                return "目前沒有任何掛號紀錄。";
            }
            String lines = list.stream()
                    .sorted(Comparator.comparing(AppointmentClient.AppointmentView::appointmentTime,
                            Comparator.nullsLast(Comparator.reverseOrder())))
                    .limit(5)
                    .map(a -> line(a, user))
                    .collect(Collectors.joining("\n"));
            return "您的掛號紀錄（最近 " + Math.min(list.size(), 5) + " 筆）：\n" + lines;
        } catch (RuntimeException e) {
            log.warn("summarize failed: {}", e.toString());
            return "查詢掛號紀錄時發生錯誤，請稍後再試。";
        }
    }

    private String line(AppointmentClient.AppointmentView a, CurrentUser user) {
        String where = "（排班資料暫時無法取得）";
        try {
            var s = scheduleClient.get(a.scheduleId(), user.authorization());
            if (s != null) {
                where = "%s %s %s %s 醫師".formatted(s.workDate(), shift(s.shiftType()),
                        s.department(), clip(s.doctorName(), 20));
            }
        } catch (RuntimeException ignored) {
            // 取不到排班細節時，仍列出預約本身
        }
        String note = (a.failReason() == null || a.failReason().isBlank())
                ? "" : "（原因：" + clip(a.failReason(), 60) + "）";
        return "#%d %s — %s%s".formatted(a.id(), where, statusText(a.status()), note);
    }

    private static String shift(String t) {
        if (t == null) return "";
        return switch (t) {
            case "MORNING" -> "早診";
            case "AFTERNOON" -> "午診";
            case "EVENING" -> "晚診";
            default -> t;
        };
    }

    private static String statusText(String s) {
        if (s == null) return "狀態未知";
        return switch (s) {
            case "PENDING" -> "處理中";
            case "CONFIRMED" -> "已確認";
            case "REJECTED" -> "被拒絕";
            case "FAILED" -> "處理失敗";
            case "CANCELLED" -> "已取消";
            default -> s;
        };
    }

    private static String clip(String s, int max) {
        if (s == null) return "";
        return s.length() <= max ? s : s.substring(0, max);
    }
}