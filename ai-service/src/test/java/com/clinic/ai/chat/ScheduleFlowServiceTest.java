package com.clinic.ai.chat;

import static com.clinic.ai.support.TestData.sv;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.clinic.ai.client.ScheduleClient;
import com.clinic.ai.security.CurrentUser;
import com.clinic.ai.support.TestData;
import com.clinic.ai.tools.BookingService;
import com.clinic.ai.tools.PendingBookingStore;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class ScheduleFlowServiceTest {

    private static final PendingBookingStore.Pending PENDING =
            new PendingBookingStore.Pending("p1", "u1", 6L, "摘要", Instant.now().plusSeconds(300));

    private final ScheduleClient schedules = mock(ScheduleClient.class);
    private final BookingService booking = mock(BookingService.class);
    private final ScheduleFlowService flow = new ScheduleFlowService(schedules, booking);
    private final List<String> departments = List.of("內科", "外科");
    private final CurrentUser user = TestData.USER;

    private String reply(String message) {
        return flow.handle(user, message, departments).orElseThrow().reply();
    }

    @Test
    void ignoresUnrelatedAndExcludedMessages() {
        assertThat(flow.handle(user, "你好", departments)).isEmpty();
        assertThat(flow.handle(user, "我想取消掛號", departments)).isEmpty();
        assertThat(flow.handle(user, "請問幾點營業", departments)).isEmpty();
        assertThat(flow.handle(user, null, departments)).isEmpty();
    }

    @Test
    void reportsMissingScheduleData() {
        assertThat(flow.handle(user, "我想掛明天內科", List.of()).orElseThrow().reply())
                .contains("沒有可預約的門診資料");
    }

    @Test
    void asksForMissingInformation() {
        assertThat(reply("我想掛號")).contains("日期與科別").contains("內科、外科");
        assertThat(reply("我想掛內科")).contains("哪一天");
        assertThat(reply("我想掛明天")).contains("哪個科別");
    }

    @Test
    void createsPendingBooking() {
        when(booking.prepare(any(), any(), any(), any(), any()))
                .thenReturn(new BookingService.Result(BookingService.Status.CREATED, "2026-12-17 午診 外科 李小華 醫師", PENDING));
        var out = flow.handle(user, "我想掛明天外科下午", departments).orElseThrow();
        assertThat(out.pending()).containsExactly(PENDING);
        assertThat(out.reply()).contains("已整理好這筆掛號").contains("確認掛號");
        verify(booking).prepare(eq(user), eq(TestData.today().plusDays(1)), eq("外科"), eq("午診"), isNull());
    }

    @ParameterizedTest
    @CsvSource({"MULTIPLE,符合的門診有多個", "NO_SESSION,沒有符合且還有名額", "DUPLICATE,已經掛過",
            "PAST_DATE,不能掛過去", "NO_PATIENT,找不到與此帳號", "UNKNOWN_DEPARTMENT,診所目前的門診科別", "ERROR,發生錯誤"})
    void mapsEveryFailureStatus(BookingService.Status status, String expected) {
        when(booking.prepare(any(), any(), any(), any(), any()))
                .thenReturn(new BookingService.Result(status, "細節", null));
        assertThat(reply("我想掛明天內科")).contains(expected);
    }

    @Test
    void listsSchedulesFromDatabaseOnly() {
        String date = TestData.today().plusDays(2).toString();
        when(schedules.find(eq(date), eq("外科"), anyString())).thenReturn(List.of(
                sv(2, "李小華", date, "AFTERNOON", "外科", 15), sv(3, "王大明", date, "MORNING", "外科", 5)));
        String r = reply(date + "外科有哪些門診");
        assertThat(r).contains("外科 早診 王大明 醫師（剩餘 5 名）").contains("外科 午診 李小華 醫師（剩餘 15 名）");
        assertThat(r.indexOf("早診")).isLessThan(r.indexOf("午診"));
    }

    @Test
    void listHandlesEmptyPastAndErrors() {
        String date = TestData.today().plusDays(2).toString();
        assertThat(reply(date + "外科有哪些門診")).contains("沒有門診");
        assertThat(reply("2020-01-01外科有哪些門診")).contains("不能查詢過去的日期");
        when(schedules.find(anyString(), any(), anyString())).thenThrow(new RuntimeException("down"));
        assertThat(reply(date + "外科有哪些門診")).contains("發生錯誤");
    }

    @Test
    void parsesDates() {
        LocalDate t = LocalDate.of(2026, 12, 16);
        assertThat(ScheduleFlowService.parseDate("今天", t)).contains(t);
        assertThat(ScheduleFlowService.parseDate("明天", t)).contains(t.plusDays(1));
        assertThat(ScheduleFlowService.parseDate("後天", t)).contains(t.plusDays(2));
        assertThat(ScheduleFlowService.parseDate("大後天", t)).contains(t.plusDays(3));
        assertThat(ScheduleFlowService.parseDate("2026-12-17", t)).contains(LocalDate.of(2026, 12, 17));
        assertThat(ScheduleFlowService.parseDate("12/18", t)).contains(LocalDate.of(2026, 12, 18));
        assertThat(ScheduleFlowService.parseDate("12月19日", t)).contains(LocalDate.of(2026, 12, 19));
        assertThat(ScheduleFlowService.parseDate("2026-13-45", t)).isEmpty();
        assertThat(ScheduleFlowService.parseDate("沒有日期", t)).isEmpty();
        assertThat(Optional.of(1)).isPresent();
    }
}