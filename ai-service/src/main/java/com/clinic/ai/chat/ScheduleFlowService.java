package com.clinic.ai.chat;

import com.clinic.ai.client.ScheduleClient;
import com.clinic.ai.security.CurrentUser;
import com.clinic.ai.tools.BookingService;
import com.clinic.ai.tools.PendingBookingStore;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;

/** 查門診、準備掛號：答案完全由資料庫決定，由程式直接處理，不經過模型 */
@Service
public class ScheduleFlowService {

    public record Outcome(String reply, List<PendingBookingStore.Pending> pending) {}

    private static final ZoneId ZONE = ZoneId.of("Asia/Taipei");
    private static final Pattern BOOK = Pattern.compile(
            "想掛|要掛|幫我掛|我要掛|掛個|掛一個|想預約|要預約|幫我預約|我要預約");
    private static final Pattern LIST = Pattern.compile("門診|時段|名額|排班|醫師|醫生|看診");
    /** 這些說法不是要查或要掛，交給其他規則或模型 */
    private static final Pattern NOT_FLOW = Pattern.compile(
            "取消|改期|更改|身分證|身份證|別人|他人|怎麼|如何|能不能|能否|可不可以|看診時間|營業時間|幾點");
    private static final Pattern ISO = Pattern.compile("(\\d{4})-(\\d{1,2})-(\\d{1,2})");
    private static final Pattern MONTH_DAY = Pattern.compile("(\\d{1,2})\\s*[/月]\\s*(\\d{1,2})\\s*[日號号]?");

    private final ScheduleClient scheduleClient;
    private final BookingService booking;

    public ScheduleFlowService(ScheduleClient scheduleClient, BookingService booking) {
        this.scheduleClient = scheduleClient;
        this.booking = booking;
    }

    public Optional<Outcome> handle(CurrentUser user, String message, List<String> departments) {
        if (message == null || NOT_FLOW.matcher(message).find()) {
            return Optional.empty();
        }
        LocalDate today = LocalDate.now(ZONE);
        Optional<LocalDate> date = parseDate(message, today);
        boolean book = BOOK.matcher(message).find();
        boolean list = !book && date.isPresent() && LIST.matcher(message).find();
        if (!book && !list) {
            return Optional.empty();
        }
        if (departments.isEmpty()) {
            return Optional.of(text("目前沒有可預約的門診資料，請稍後再試或洽櫃台。"));
        }
        String dept = departments.stream().filter(message::contains)
                .max(Comparator.comparingInt(String::length)).orElse(null);
        return Optional.of(book
                ? book(user, message, date.orElse(null), dept, departments)
                : list(user, date.get(), dept, today));
    }

    private Outcome book(CurrentUser user, String message, LocalDate date, String dept, List<String> departments) {
        String names = String.join("、", departments);
        if (date == null && dept == null) {
            return text("請告訴我想掛的日期與科別（現有科別：" + names + "），例如「我想掛明天內科」。");
        }
        if (date == null) {
            return text("請告訴我要掛哪一天，例如「我想掛明天" + dept + "」，或寫成「我想掛 2026-12-17 " + dept + "」。");
        }
        if (dept == null) {
            return text("請告訴我要掛哪個科別（現有科別：" + names + "）。");
        }
        BookingService.Result r = booking.prepare(user, date, dept, parseShift(message),
                doctorIn(user, message, date, dept));
        return switch (r.status()) {
            case CREATED -> new Outcome("已整理好這筆掛號：" + r.detail()
                    + "。請按下畫面上的「確認掛號」按鈕送出申請。", List.of(r.pending()));
            case MULTIPLE -> text("符合的門診有多個：" + r.detail()
                    + "。請說明要哪一診，例如「我想掛" + date + " " + dept + "午診」。");
            case NO_SESSION -> text(date + " " + dept + " 沒有符合且還有名額的門診。");
            case DUPLICATE -> text("您已經掛過這個時段，不需要重複掛號。");
            case PAST_DATE -> text("不能掛過去的日期。");
            case NO_PATIENT -> text("找不到與此帳號對應的病患資料，無法掛號，請洽櫃台。");
            case UNKNOWN_DEPARTMENT -> text("診所目前的門診科別有：" + r.detail() + "。");
            case ERROR -> text("準備掛號時發生錯誤，請稍後再試。");
        };
    }

    private Outcome list(CurrentUser user, LocalDate date, String dept, LocalDate today) {
        if (date.isBefore(today)) {
            return text("不能查詢過去的日期。");
        }
        try {
            var sessions = scheduleClient.find(date.toString(), dept, user.authorization());
            String scope = date + (dept == null ? "" : " " + dept);
            if (sessions.isEmpty()) {
                return text(scope + " 沒有門診。");
            }
            String lines = sessions.stream()
                    .sorted(Comparator.comparing(ScheduleClient.ScheduleView::department,
                                    Comparator.nullsLast(Comparator.<String>naturalOrder()))
                            .thenComparingInt(s -> shiftOrder(s.shiftType())))
                    .limit(20)
                    .map(s -> "- %s %s %s 醫師（剩餘 %d 名）".formatted(s.department(),
                            BookingService.labelOf(s.shiftType()), clip(s.doctorName(), 20),
                            s.availableSlots() == null ? 0 : s.availableSlots()))
                    .collect(Collectors.joining("\n"));
            return text(scope + " 的門診：\n" + lines
                    + "\n\n要掛號請告訴我，例如「我想掛" + date + " " + sessions.get(0).department() + "」。");
        } catch (RuntimeException e) {
            return text("查詢門診時發生錯誤，請稍後再試。");
        }
    }

    private String doctorIn(CurrentUser user, String message, LocalDate date, String dept) {
        try {
            return scheduleClient.find(date.toString(), dept, user.authorization()).stream()
                    .map(ScheduleClient.ScheduleView::doctorName)
                    .filter(n -> n != null && !n.isBlank() && message.contains(n))
                    .findFirst().orElse(null);
        } catch (RuntimeException e) {
            return null;
        }
    }

    static Optional<LocalDate> parseDate(String m, LocalDate today) {
        try {
            if (m.contains("大後天")) return Optional.of(today.plusDays(3));
            if (m.contains("後天")) return Optional.of(today.plusDays(2));
            if (m.contains("明天")) return Optional.of(today.plusDays(1));
            if (m.contains("今天")) return Optional.of(today);
            Matcher iso = ISO.matcher(m);
            if (iso.find()) {
                return Optional.of(LocalDate.of(Integer.parseInt(iso.group(1)),
                        Integer.parseInt(iso.group(2)), Integer.parseInt(iso.group(3))));
            }
            Matcher md = MONTH_DAY.matcher(m);
            if (md.find()) {
                return Optional.of(LocalDate.of(today.getYear(),
                        Integer.parseInt(md.group(1)), Integer.parseInt(md.group(2))));
            }
        } catch (DateTimeException | NumberFormatException e) {
            // 日期不合法時視為沒有日期
        }
        return Optional.empty();
    }

    private static String parseShift(String m) {
        if (m.contains("早診") || m.contains("早上") || m.contains("上午")) return "早診";
        if (m.contains("午診") || m.contains("下午")) return "午診";
        if (m.contains("晚診") || m.contains("晚上")) return "晚診";
        return null;
    }

    private static int shiftOrder(String code) {
        if (code == null) return 3;
        return switch (code) {
            case "MORNING" -> 0;
            case "AFTERNOON" -> 1;
            case "EVENING" -> 2;
            default -> 3;
        };
    }

    private static String clip(String s, int max) {
        if (s == null) return "";
        return s.length() <= max ? s : s.substring(0, max);
    }

    private static Outcome text(String reply) {
        return new Outcome(reply, List.of());
    }
}