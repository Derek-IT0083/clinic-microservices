package com.clinic.ai.chat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.clinic.ai.client.AppointmentClient;
import com.clinic.ai.client.IdentityService;
import com.clinic.ai.security.CurrentUser;
import com.clinic.ai.support.TestData;
import com.clinic.ai.tools.PendingBookingStore;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

class ChatControllerTest {

    private final ChatService chatService = mock(ChatService.class);
    private final PendingBookingStore store = new PendingBookingStore();
    private final IdentityService identity = mock(IdentityService.class);
    private final AppointmentClient appointments = mock(AppointmentClient.class);
    private final ChatController controller = new ChatController(chatService, store, identity, appointments);
    private final org.springframework.security.oauth2.jwt.Jwt jwt = TestData.jwt("u1", "patient01", List.of("PATIENT"));

    private static void expectStatus(Runnable call, int status) {
        assertThatThrownBy(call::run).isInstanceOfSatisfying(ResponseStatusException.class,
                e -> assertThat(e.getStatusCode().value()).isEqualTo(status));
    }

    @Test
    void chatReturnsReplyDisclaimerPendingAndSources() {
        var p = new PendingBookingStore.Pending("p1", "u1", 6L, "摘要", Instant.now().plusSeconds(300));
        when(chatService.chat(any(CurrentUser.class), anyString()))
                .thenReturn(new ChatService.ChatOutcome("回答", List.of(p), List.of("a.md")));
        var reply = controller.chat(new ChatController.ChatRequest("你好"), jwt);
        assertThat(reply.reply()).isEqualTo("回答");
        assertThat(reply.disclaimer()).contains("非醫療診斷");
        assertThat(reply.pendingBookings()).extracting(ChatController.PendingView::pendingId).containsExactly("p1");
        assertThat(reply.sources()).containsExactly("a.md");
    }

    @Test
    void confirmSubmitsBookingOnce() {
        var p = store.create("u1", 6L, "摘要");
        when(identity.idNumberOf(any())).thenReturn(Optional.of("L123456789"));
        when(appointments.book(anyString(), anyLong(), anyString())).thenReturn(Map.of("ok", true));
        var result = controller.confirm(p.pendingId(), jwt);
        assertThat(result.message()).contains("已受理");
        assertThat(result.summary()).isEqualTo("摘要");
        expectStatus(() -> controller.confirm(p.pendingId(), jwt), 404);   // 同一筆不能確認第二次
    }

    @Test
    void confirmRejectsOtherUsersAndMissingPatient() {
        var p = store.create("someone-else", 6L, "摘要");
        expectStatus(() -> controller.confirm(p.pendingId(), jwt), 404);

        var mine = store.create("u1", 6L, "摘要");
        when(identity.idNumberOf(any())).thenReturn(Optional.empty());
        expectStatus(() -> controller.confirm(mine.pendingId(), jwt), 403);
    }

    @Test
    void confirmReportsDownstreamFailure() {
        var p = store.create("u1", 6L, "摘要");
        when(identity.idNumberOf(any())).thenReturn(Optional.of("L123456789"));
        when(appointments.book(anyString(), anyLong(), anyString()))
                .thenThrow(new HttpServerErrorException(HttpStatus.INTERNAL_SERVER_ERROR));
        expectStatus(() -> controller.confirm(p.pendingId(), jwt), 502);
    }
}