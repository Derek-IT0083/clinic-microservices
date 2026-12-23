package com.clinic.ai.triage;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.clinic.ai.security.CurrentUser;
import com.clinic.ai.support.TestData;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

class TriageControllerTest {

    private final TriageService service = mock(TriageService.class);
    private final TriageController controller = new TriageController(service);
    private final org.springframework.security.oauth2.jwt.Jwt jwt = TestData.jwt("u1", "p", List.of("PATIENT"));

    @Test
    void returnsServiceResult() {
        var expected = new TriageResponse("內科", Urgency.LOW, "原因", "免責");
        when(service.triage(any(CurrentUser.class), anyString())).thenReturn(expected);
        assertThat(controller.triage(new TriageController.TriageRequest("咳嗽"), jwt)).isEqualTo(expected);
    }

    @Test
    void modelFailureBecomesBadGateway() {
        when(service.triage(any(CurrentUser.class), anyString())).thenThrow(new RuntimeException("格式錯誤"));
        assertThatThrownBy(() -> controller.triage(new TriageController.TriageRequest("咳嗽"), jwt))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        e -> assertThat(e.getStatusCode().value()).isEqualTo(502));
    }
}