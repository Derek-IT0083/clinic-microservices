package com.clinic.ai.chat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import com.clinic.ai.client.ScheduleClient;
import com.clinic.ai.rag.KnowledgeService;
import com.clinic.ai.security.CurrentUser;
import com.clinic.ai.support.FakeChatClient;
import com.clinic.ai.support.TestData;
import com.clinic.ai.tools.AppointmentSummaryService;
import com.clinic.ai.tools.ClinicTools;
import com.clinic.ai.tools.PendingBookingStore;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.core.io.ByteArrayResource;


class ChatServiceTest {

    private final CurrentUser user = TestData.USER;
    private final ScheduleClient schedules = mock(ScheduleClient.class);
    private final AppointmentSummaryService summary = mock(AppointmentSummaryService.class);
    private final KnowledgeService knowledge = mock(KnowledgeService.class);
    private final ScheduleFlowService flow = mock(ScheduleFlowService.class);

    @BeforeEach
    void setUp() {
        when(schedules.departments(anyString())).thenReturn(List.of("內科", "外科"));
    }

    private ChatService service(ChatClient client, String mode) {
        return new ChatService(client, TestData.props("http://x"), schedules, mock(ClinicTools.class),
                summary, knowledge, flow, mode, true, 0.60, new ByteArrayResource(new byte[0]));
    }

    private static KnowledgeService.Hit hit(String source, double score, String text) {
        return new KnowledgeService.Hit(source, 0, score, text);
    }

    @Test
    void myAppointmentsAreAnsweredByProgram() {
        when(summary.summarize(user)).thenReturn("紀錄");
        var out = service(null, "quote").chat(user, "我的預約有哪些");
        assertThat(out.reply()).isEqualTo("紀錄");
        assertThat(out.pending()).isEmpty();
    }

    @Test
    void unknownDepartmentIsAnsweredByProgram() {
        var out = service(null, "quote").chat(user, "你們有骨科嗎");
        assertThat(out.reply()).contains("內科、外科").contains("「骨科」我沒有資料");
        var emergency = service(null, "quote").chat(user, "我胸痛，想看骨科");
        assertThat(emergency.reply()).startsWith("若症狀嚴重，請立即就醫或撥打 119。");
    }

    @Test
    void noDepartmentDataBlocksScheduleQuestions() {
        when(schedules.departments(anyString())).thenReturn(List.of());
        assertThat(service(null, "quote").chat(user, "我想掛號").reply()).contains("沒有可預約的門診資料");
    }

    @Test
    void scheduleFlowResultIsReturnedAsIs() {
        var p = new PendingBookingStore.Pending("p1", "u1", 6L, "摘要", Instant.now().plusSeconds(300));
        when(flow.handle(any(), eq("我想掛明天內科"), any()))
                .thenReturn(Optional.of(new ScheduleFlowService.Outcome("已整理", List.of(p))));
        var out = service(null, "quote").chat(user, "我想掛明天內科");
        assertThat(out.reply()).isEqualTo("已整理");
        assertThat(out.pending()).containsExactly(p);
        assertThat(out.sources()).isEmpty();
    }

    @Test
    void factQuestionWithoutDocumentsIsRefused() {
        assertThat(service(null, "quote").chat(user, "請問你們幾點營業？").reply())
                .isEqualTo("這部分我沒有確切資料，請洽櫃台。");
    }

    @Test
    void quoteModeReturnsDocumentTextWithoutModel() {
        when(knowledge.retrieve(anyString()))
                .thenReturn(List.of(hit("clinic-guide.md", 0.63, "# 停車資訊\n診所不提供停車位")));
        var out = service(null, "quote").chat(user, "停車怎麼收費？");
        assertThat(out.reply()).isEqualTo("【停車資訊】\n診所不提供停車位\n\n（以上摘自診所文件）");
        assertThat(out.sources()).containsExactly("clinic-guide.md");
    }

    @Test
    void quoteModeIncludesSecondHitOnlyWhenClose() {
        when(knowledge.retrieve(anyString())).thenReturn(List.of(
                hit("a.md", 0.70, "# 甲\n內容甲"), hit("b.md", 0.67, "# 乙\n內容乙")));
        var both = service(null, "quote").chat(user, "停車怎麼收費？");
        assertThat(both.reply()).contains("【甲】").contains("【乙】");
        assertThat(both.sources()).containsExactly("a.md", "b.md");

        when(knowledge.retrieve(anyString())).thenReturn(List.of(
                hit("a.md", 0.70, "# 甲\n內容甲"), hit("b.md", 0.60, "# 乙\n內容乙")));
        var one = service(null, "quote").chat(user, "停車怎麼收費？");
        assertThat(one.reply()).contains("【甲】").doesNotContain("【乙】");
    }

    @Test
    void emergencyIsNeverQuotedFromDocuments() {
        when(knowledge.retrieve(anyString())).thenReturn(List.of(hit("a.md", 0.9, "# 甲\n內容")));
        var out = service(FakeChatClient.replying("請立即就醫或撥打 119", null), "quote").chat(user, "我胸痛喘不過氣");
        assertThat(out.reply()).startsWith("請立即就醫");
    }

    @Test
    void generateModeUsesModelAndKeepsSources() {
        when(knowledge.retrieve(anyString())).thenReturn(List.of(hit("a.md", 0.9, "# 甲\n內容")));
        var out = service(FakeChatClient.replying("模型回答", null), "generate").chat(user, "停車怎麼收費？");
        assertThat(out.reply()).isEqualTo("模型回答");
        assertThat(out.sources()).containsExactly("a.md");

        var refused = service(FakeChatClient.replying("這部分我沒有確切資料", null), "generate")
                .chat(user, "停車怎麼收費？");
        assertThat(refused.sources()).isEmpty();
    }

    @Test
    void modelCannotMentionConfirmButtonWithoutPendingBooking() {
        var out = service(FakeChatClient.replying("請按下確認掛號按鈕", null), "quote").chat(user, "你好");
        assertThat(out.reply()).contains("目前還沒有建立待確認的掛號");
    }

    @Test
    void modelCannotMentionDepartmentsTheClinicLacks() {
        var out = service(FakeChatClient.replying("我們有婦產科門診", null), "quote").chat(user, "你好");
        assertThat(out.reply()).contains("診所目前的門診科別有：內科、外科");
    }

    @Test
    void ragDisabledSkipsRetrievalAndUsesTheModel() {
        var svc = new ChatService(FakeChatClient.replying("模型回答", null), TestData.props("http://x"), schedules,
                mock(ClinicTools.class), summary, knowledge, flow, "quote", false, 0.60, new ByteArrayResource(new byte[0]));

        var out = svc.chat(user, "請問停車怎麼收費？");

        assertThat(out.reply()).isEqualTo("模型回答");
        assertThat(out.sources()).isEmpty();
        verify(knowledge, never()).retrieve(anyString());
    }

    @Test
    void quoteModeIgnoresWeakHitsAndRefusesFactQuestions() {
        when(knowledge.retrieve(anyString())).thenReturn(List.of(hit("clinic-guide.md", 0.59, "# 停車資訊\n診所不提供停車位")));
        var out = service(null, "quote").chat(user, "診所幾點營業？");
        assertThat(out.reply()).isEqualTo("這部分我沒有確切資料，請洽櫃台。");
        assertThat(out.sources()).isEmpty();
    }

    @Test
    void quoteModeWithOnlyWeakHitsFallsBackToTheModelWithoutSources() {
        when(knowledge.retrieve(anyString())).thenReturn(List.of(hit("clinic-guide.md", 0.58, "# 停車資訊\n診所不提供停車位")));
        var out = service(FakeChatClient.replying("模型回答", null), "quote").chat(user, "你好嗎");
        assertThat(out.reply()).isEqualTo("模型回答");
        assertThat(out.sources()).isEmpty();
    }

    @Test
    void paymentQuestionsWithoutDocumentsAreRefused() {
        assertThat(service(null, "quote").chat(user, "診所可以刷信用卡嗎？").reply())
                .isEqualTo("這部分我沒有確切資料，請洽櫃台。");
    }
}