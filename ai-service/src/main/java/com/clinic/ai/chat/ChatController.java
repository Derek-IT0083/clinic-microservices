package com.clinic.ai.chat;

import com.clinic.ai.client.AppointmentClient;
import com.clinic.ai.client.IdentityService;
import com.clinic.ai.security.CurrentUser;
import com.clinic.ai.tools.PendingBookingStore;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.server.ResponseStatusException;

@Tag(name = "AI 諮詢助理", description = "病患諮詢對話、分診引導與掛號確認")
@RestController
@RequestMapping("/api/ai")
public class ChatController {

    private static final Logger log = LoggerFactory.getLogger(ChatController.class);
    public static final String DISCLAIMER = "以上內容僅供參考，非醫療診斷。";

    public record ChatRequest(@NotBlank @Size(max = 1000) String message) {}
    public record PendingView(String pendingId, String summary) {}
    public record ChatReply(String reply, String disclaimer, List<PendingView> pendingBookings, List<String> sources) {}
    public record ConfirmResult(String message, String summary) {}

    private final ChatService chatService;
    private final PendingBookingStore pendingStore;
    private final IdentityService identity;
    private final AppointmentClient appointmentClient;

    public ChatController(ChatService chatService, PendingBookingStore pendingStore,
                          IdentityService identity, AppointmentClient appointmentClient) {
        this.chatService = chatService;
        this.pendingStore = pendingStore;
        this.identity = identity;
        this.appointmentClient = appointmentClient;
    }

    @Operation(summary = "諮詢助理聊天", description = "回應含引用來源 sources 與待確認掛號 pendingBookings")
    @PostMapping("/chat")
    public ChatReply chat(@Valid @RequestBody ChatRequest req, @AuthenticationPrincipal Jwt jwt) {
        CurrentUser user = CurrentUser.from(jwt);
        var out = chatService.chat(user, req.message());
        var views = out.pending().stream()
                .map(p -> new PendingView(p.pendingId(), p.summary())).toList();
        return new ChatReply(out.reply(), DISCLAIMER, views, out.sources());
    }

    /** 使用者按下「確認掛號」後，由前端呼叫。這個端點不經過模型。 */
    @Operation(summary = "確認掛號（使用者按下按鈕後才會送出）")
    @PostMapping("/bookings/{pendingId}/confirm")
    public ConfirmResult confirm(@PathVariable String pendingId, @AuthenticationPrincipal Jwt jwt) {
        CurrentUser user = CurrentUser.from(jwt);
        var pending = pendingStore.take(pendingId, user.id())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                        "待確認的掛號不存在或已過期"));
        String idNumber = identity.idNumberOf(user)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN,
                        "找不到與此帳號對應的病患資料"));
        try {
            appointmentClient.book(idNumber, pending.scheduleId(), user.authorization());
        } catch (RestClientResponseException e) {
            log.warn("book failed: status={} body={}", e.getStatusCode(), e.getResponseBodyAsString());
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "掛號申請未成功，請稍後再試或洽櫃台");
        }
        return new ConfirmResult(
                "掛號申請已受理，處理中。請稍後詢問「我的預約」查看結果。", pending.summary());
    }
}