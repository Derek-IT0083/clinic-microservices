package com.clinic.ai.triage;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.clinic.ai.client.ScheduleClient;
import com.clinic.ai.support.FakeChatClient;
import com.clinic.ai.support.TestData;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ByteArrayResource;

class TriageServiceTest {

    private final ScheduleClient schedules = mock(ScheduleClient.class);

    private TriageResponse run(TriageModelOutput out) {
        when(schedules.departments(anyString())).thenReturn(List.of("內科", "外科"));
        var service = new TriageService(FakeChatClient.replying(null, out), schedules,
                TestData.props("http://x"), new ByteArrayResource(new byte[0]));
        return service.triage(TestData.USER, "症狀");
    }

    @Test
    void keepsDepartmentFromAllowedList() {
        var r = run(new TriageModelOutput("外科", Urgency.LOW, "原因"));
        assertThat(r.suggestedDepartment()).isEqualTo("外科");
        assertThat(r.urgency()).isEqualTo(Urgency.LOW);
        assertThat(r.disclaimer()).isEqualTo("僅供參考，非醫療診斷。");
    }

    @Test
    void replacesDepartmentsOutsideTheList() {
        assertThat(run(new TriageModelOutput("骨科", Urgency.LOW, "原因")).suggestedDepartment()).isEqualTo("無法判定");
        assertThat(run(new TriageModelOutput(null, Urgency.LOW, "原因")).suggestedDepartment()).isEqualTo("無法判定");
    }

    @Test
    void defaultsUrgencyAndAddsEmergencyNoteForHigh() {
        assertThat(run(new TriageModelOutput("內科", null, "原因")).urgency()).isEqualTo(Urgency.MEDIUM);
        assertThat(run(new TriageModelOutput("內科", Urgency.HIGH, "原因")).disclaimer()).contains("119");
    }
}