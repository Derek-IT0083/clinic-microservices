package com.clinic.ai.tools;

import static com.clinic.ai.support.TestData.sv;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.clinic.ai.client.ScheduleClient;
import com.clinic.ai.support.TestData;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.model.ToolContext;

class ClinicToolsTest {

    private final ScheduleClient schedules = mock(ScheduleClient.class);
    private final AppointmentSummaryService summary = mock(AppointmentSummaryService.class);
    private final BookingService booking = mock(BookingService.class);
    private final ClinicTools tools = new ClinicTools(schedules, summary, booking);
    private final List<PendingBookingStore.Pending> pending = new ArrayList<>();
    private final ToolContext ctx = new ToolContext(
            Map.of(ClinicTools.CTX_USER, TestData.USER, ClinicTools.CTX_PENDING, pending));
    private final String date = TestData.today().plusDays(2).toString();

    @Test
    void findSchedulesValidatesInput() {
        assertThat(tools.findSchedules("abc", null, ctx).toString()).contains("日期格式錯誤");
        assertThat(tools.findSchedules("2020-01-01", null, ctx).toString()).contains("不能查詢過去的日期");
        when(schedules.departments(anyString())).thenReturn(List.of("內科"));
        assertThat(tools.findSchedules(date, "骨科", ctx).toString()).contains("查無此科別").contains("內科");
    }

    @Test
    void findSchedulesReturnsDatabaseRows() {
        when(schedules.departments(anyString())).thenReturn(List.of("外科"));
        when(schedules.find(eq(date), eq("外科"), anyString()))
                .thenReturn(List.of(sv(2, "李小華", date, "AFTERNOON", "外科", 15)));
        Object result = tools.findSchedules(date, "外科", ctx);
        assertThat((List<?>) result).hasSize(1);
        assertThat(((List<?>) result).get(0)).isInstanceOf(ClinicTools.ScheduleBrief.class);
    }

    @Test
    void findSchedulesEmptyAndFailure() {
        when(schedules.find(eq(date), any(), anyString())).thenReturn(List.of());
        assertThat(tools.findSchedules(date, null, ctx).toString()).contains("沒有符合的門診");
        when(schedules.find(eq(date), any(), anyString())).thenThrow(new RuntimeException("down"));
        assertThat(tools.findSchedules(date, null, ctx).toString()).contains("發生錯誤");
    }

    @Test
    void myAppointmentsDelegates() {
        when(summary.summarize(TestData.USER)).thenReturn("紀錄");
        assertThat(tools.myAppointments(ctx)).isEqualTo("紀錄");
    }

    @Test
    void prepareBookingRejectsBadDate() {
        assertThat(tools.prepareBooking("abc", "內科", null, null, ctx)).contains("日期格式錯誤");
    }

    @Test
    void prepareBookingRegistersPendingOnlyWhenCreated() {
        var p = new PendingBookingStore.Pending("p1", "u1", 6L, "摘要", java.time.Instant.now().plusSeconds(300));
        when(booking.prepare(any(), any(), any(), any(), any()))
                .thenReturn(new BookingService.Result(BookingService.Status.CREATED, "摘要", p));
        assertThat(tools.prepareBooking(date, "內科", " ", null, ctx)).contains("已建立待確認的掛號").contains("摘要");
        assertThat(pending).containsExactly(p);
    }

    @Test
    void prepareBookingMapsFailureStatuses() {
        for (var status : BookingService.Status.values()) {
            if (status == BookingService.Status.CREATED) {
                continue;
            }
            when(booking.prepare(any(), any(), any(), any(), any()))
                    .thenReturn(new BookingService.Result(status, "細節", null));
            assertThat(tools.prepareBooking(date, "內科", null, null, ctx)).isNotBlank().doesNotContain("已建立");
        }
        assertThat(pending).isEmpty();
    }
}