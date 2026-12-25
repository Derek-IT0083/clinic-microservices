package com.clinic.ai.tools;

import static com.clinic.ai.support.TestData.av;
import static com.clinic.ai.support.TestData.sv;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.clinic.ai.client.AppointmentClient;
import com.clinic.ai.client.IdentityService;
import com.clinic.ai.client.ScheduleClient;
import com.clinic.ai.security.CurrentUser;
import com.clinic.ai.support.TestData;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class AppointmentSummaryServiceTest {

    private final IdentityService identity = mock(IdentityService.class);
    private final AppointmentClient appointments = mock(AppointmentClient.class);
    private final ScheduleClient schedules = mock(ScheduleClient.class);
    private final AppointmentSummaryService service = new AppointmentSummaryService(identity, appointments, schedules);
    private final CurrentUser user = TestData.USER;

    @Test
    void noPatientMapping() {
        when(identity.idNumberOf(user)).thenReturn(Optional.empty());
        assertThat(service.summarize(user)).contains("找不到與此帳號對應的病患資料");
    }

    @Test
    void emptyHistory() {
        when(identity.idNumberOf(user)).thenReturn(Optional.of("L123456789"));
        assertThat(service.summarize(user)).isEqualTo("目前沒有任何掛號紀錄。");
    }

    @Test
    void newestFirstWithScheduleDetailsAndFailureReason() {
        when(identity.idNumberOf(user)).thenReturn(Optional.of("L123456789"));
        when(appointments.byPatient("L123456789", "Bearer tok")).thenReturn(List.of(
                av(1, 6, "2026-12-10T10:00:00", "CONFIRMED", null),
                av(2, 7, "2026-12-12T10:00:00", "REJECTED", "名額已滿")));
        when(schedules.get(eq(6L), anyString())).thenReturn(sv(6, "王大明", "2026-12-12", "MORNING", "內科", 19));
        when(schedules.get(eq(7L), anyString())).thenThrow(new RuntimeException("down"));

        String r = service.summarize(user);

        assertThat(r).startsWith("您的掛號紀錄（最近 2 筆）：");
        assertThat(r.indexOf("#2")).isLessThan(r.indexOf("#1"));
        assertThat(r).contains("#1 2026-12-12 早診 內科 王大明 醫師 — 已確認")
                .contains("#2 （排班資料暫時無法取得） — 被拒絕（原因：名額已滿）");
    }

    @Test
    void showsAtMostFiveRecords() {
        when(identity.idNumberOf(user)).thenReturn(Optional.of("L123456789"));
        List<AppointmentClient.AppointmentView> many = new ArrayList<>();
        for (int i = 1; i <= 7; i++) {
            many.add(av(i, i, "2026-12-0" + i + "T10:00:00", "PENDING", null));
        }
        when(appointments.byPatient(anyString(), anyString())).thenReturn(many);
        assertThat(service.summarize(user)).contains("最近 5 筆").contains("處理中");
    }

    @Test
    void downstreamFailure() {
        when(identity.idNumberOf(user)).thenReturn(Optional.of("L123456789"));
        when(appointments.byPatient(anyString(), anyString())).thenThrow(new RuntimeException("down"));
        assertThat(service.summarize(user)).contains("發生錯誤");
    }
}