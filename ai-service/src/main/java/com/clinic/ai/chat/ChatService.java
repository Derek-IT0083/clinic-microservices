package com.clinic.ai.chat;

import com.clinic.ai.client.ScheduleClient;
import com.clinic.ai.config.ClinicProperties;
import com.clinic.ai.rag.KnowledgeService;
import com.clinic.ai.security.CurrentUser;
import com.clinic.ai.tools.AppointmentSummaryService;
import com.clinic.ai.tools.ClinicTools;
import com.clinic.ai.tools.PendingBookingStore;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Service;

@Service
public class ChatService {

    public record ChatOutcome(String reply, List<PendingBookingStore.Pending> pending,
                              List<String> sources) {}

    // ---- 「我的預約」意圖：自己、預約相關、查詢相關三者同時出現，且不是要掛號或問別人 ----
    private static final Pattern BOOKING_WORDS = Pattern.compile("預約|掛號|掛到|掛成");
    private static final Pattern QUERY_WORDS = Pattern.compile(
            "有沒有|有哪些|有幾|有預約|有掛號|成功|失敗|狀態|結果|紀錄|記錄|查詢|查看|查一下|幾號|哪一天|哪天|什麼時候|何時");
    private static final Pattern SELF = Pattern.compile("我|本人|自己");
    private static final Pattern MY_APPOINTMENT = Pattern.compile("我的(預約|掛號)");
    private static final Pattern NOT_A_QUERY = Pattern.compile(
            "想掛|要掛|幫我掛|想預約|要預約|幫我預約|可以預約|可以掛|能不能|能否|可不可以|怎麼|如何|怎樣"
                    + "|掛一個|掛個|取消|改期|更改|身分證|身份證|別人|他人|他的|她的|[A-Za-z][12][0-9]{8}");

    // ---- 其他意圖判斷 ----
    private static final Pattern EMERGENCY = Pattern.compile(
            "胸痛|胸口痛|喘不過氣|呼吸困難|意識不清|昏倒|大量出血|中風|抽搐");
    private static final Pattern SCHEDULE_INTENT = Pattern.compile(
            "門診|名額|排班|想掛|要掛|幫我掛|想預約|要預約|幫我預約|掛.{0,8}科|有沒有.{0,4}醫師");
    private static final Pattern FACT_QUESTION = Pattern.compile(
            "收費|費用|價格|價錢|多少錢|營業|休診|幾點|地址|地點|電話|交通|怎麼去|停車|販售|銷售|賣"
                    + "|有提供|提供.{0,4}服務|證明|收據|健保|保險|退費|規定|須知|流程|需要帶|要帶|攜帶"
                    + "|刷卡|信用卡|付款|支付|現金|轉帳");
    private static final Pattern TOOL_TOPIC = Pattern.compile(
            "門診|名額|排班|掛號|預約|醫師|醫生|科|看診日|今天|明天|後天|幾號");
    private static final Pattern ACTION_OR_SCHEDULE = Pattern.compile(
            "想掛|要掛|幫我掛|想預約|要預約|幫我預約|門診|名額|排班|醫師|醫生|今天|明天|後天|幾號|有沒有.{0,4}科");

    /** 常見科別名稱。診所沒有的科別，不讓模型或使用者的說法被當成事實 */
    private static final List<String> COMMON_DEPARTMENTS = List.of(
            "婦產科", "兒科", "骨科", "眼科", "耳鼻喉科", "皮膚科", "神經科", "神經內科", "神經外科",
            "心臟科", "心臟內科", "泌尿科", "精神科", "牙科", "家醫科", "家庭醫學科", "復健科",
            "呼吸科", "腸胃科", "腎臟科", "內分泌科", "新陳代謝科", "整形外科", "血液腫瘤科",
            "風濕免疫科", "急診科");

    private final ChatClient chatClient;
    private final ClinicProperties props;
    private final Resource systemPrompt;
    private final ScheduleClient scheduleClient;
    private final ClinicTools tools;
    private final AppointmentSummaryService summaryService;
    private final KnowledgeService knowledgeService;
    private final ScheduleFlowService scheduleFlow;
    private final String answerMode;
    private final boolean ragEnabled;
    private final double quoteMinScore;

    public ChatService(@Qualifier("chatClient") ChatClient chatClient,
                       ClinicProperties props,
                       ScheduleClient scheduleClient,
                       ClinicTools tools,
                       AppointmentSummaryService summaryService,
                       KnowledgeService knowledgeService,
                       ScheduleFlowService scheduleFlow,
                       @Value("${rag.answer-mode:quote}") String answerMode,
                       @Value("${rag.enabled:true}") boolean ragEnabled,
                       @Value("${rag.quote-min-score:0.605}") double quoteMinScore,
                       @Value("${ai.prompts.system}") Resource systemPrompt) {
        this.chatClient = chatClient;
        this.props = props;
        this.scheduleClient = scheduleClient;
        this.tools = tools;
        this.summaryService = summaryService;
        this.knowledgeService = knowledgeService;
        this.scheduleFlow = scheduleFlow;
        this.answerMode = answerMode;
        this.ragEnabled = ragEnabled;
        this.quoteMinScore = quoteMinScore;
        this.systemPrompt = systemPrompt;
    }

    public static String conversationId(CurrentUser user) {
        return "chat:" + user.id();
    }

    public ChatOutcome chat(CurrentUser user, String message) {
        boolean emergency = EMERGENCY.matcher(message).find();
        String alert = emergency ? "若症狀嚴重，請立即就醫或撥打 119。" : "";

        // 1. 查自己的掛號紀錄：程式直接回答
        if (isMyAppointmentsQuery(message)) {
            return new ChatOutcome(summaryService.summarize(user), List.of(), List.of());
        }

        List<String> departments = departmentList(user);

        // 2. 問到診所沒有的科別：程式直接回答
        Optional<String> asked = unknownDepartmentIn(message, departments);
        if (asked.isPresent()) {
            return new ChatOutcome(alert + "診所目前的門診科別有：" + String.join("、", departments)
                    + "。「" + asked.get() + "」我沒有資料，請洽櫃台。", List.of(), List.of());
        }

        // 3. 沒有任何門診資料時，不讓模型自行解釋
        if (departments.isEmpty() && !emergency && SCHEDULE_INTENT.matcher(message).find()) {
            return new ChatOutcome("目前沒有可預約的門診資料，請稍後再試或洽櫃台。", List.of(), List.of());
        }

        // 4. 查門診、準備掛號：程式直接處理
        if (!emergency) {
            Optional<ScheduleFlowService.Outcome> flow = scheduleFlow.handle(user, message, departments);
            if (flow.isPresent()) {
                return new ChatOutcome(flow.get().reply(), flow.get().pending(), List.of());
            }
        }

        // 5. RAG：檢索診所文件
        List<KnowledgeService.Hit> hits = ragEnabled ? knowledgeService.retrieve(message) : List.of();
        boolean quote = "quote".equalsIgnoreCase(answerMode);
        // 引用原文模式只相信夠高分的片段：介於一般門檻與 quoteMinScore 之間的，視為「沒有可靠的資料」
        List<KnowledgeService.Hit> reliable = quote
                ? hits.stream().filter(h -> h.score() >= quoteMinScore).toList()
                : hits;
        List<String> sources = reliable.stream().map(KnowledgeService.Hit::source).distinct().toList();

        if (ragEnabled && reliable.isEmpty() && isUnansweredFactQuestion(message)) {
            return new ChatOutcome("這部分我沒有確切資料，請洽櫃台。", List.of(), List.of());
        }

        // 6. 引用原文模式：直接回覆文件內容，不經過模型
        if (quote && !reliable.isEmpty() && !emergency && !ACTION_OR_SCHEDULE.matcher(message).find()) {
            double top = reliable.get(0).score();
            List<KnowledgeService.Hit> picked = reliable.stream()
                    .filter(h -> h.score() >= top - 0.05)
                    .limit(2)
                    .toList();
            String quoted = picked.stream().map(h -> formatQuote(h.text()))
                    .collect(Collectors.joining("\n\n"));
            return new ChatOutcome(quoted + "\n\n（以上摘自診所文件）", List.of(),
                    picked.stream().map(KnowledgeService.Hit::source).distinct().toList());
        }

        // 7. 其餘交給模型（可呼叫工具）
        LocalDate today = LocalDate.now(ZoneId.of("Asia/Taipei"));
        String departmentsText = departments.isEmpty()
                ? "（目前無法取得科別資料。請告訴使用者暫時無法提供科別資訊，不要列出任何科別名稱）"
                : String.join("、", departments);
        String knowledgeText = !ragEnabled
                ? "（診所資料庫未啟用）"
                : reliable.isEmpty()
                ? "（沒有找到相關資料。使用者若詢問診所的事實，請回答「這部分我沒有確切資料，請洽櫃台」，不可自行回答。）"
                : reliable.stream().map(h -> "- " + h.text().replace("\n", " "))
                        .collect(Collectors.joining("\n"));
        List<PendingBookingStore.Pending> pending = new CopyOnWriteArrayList<>();

        String reply = chatClient.prompt()
                .system(s -> s.text(systemPrompt)
                        .param("clinicName", props.name())
                        .param("today", today.toString())
                        .param("tomorrow", today.plusDays(1).toString())
                        .param("role", user.role())
                        .param("departments", departmentsText)
                        .param("knowledge", knowledgeText))
                .user(u -> u.text("{question}").param("question", message))
                .tools(tools)
                .toolContext(Map.of(
                        ClinicTools.CTX_USER, user,
                        ClinicTools.CTX_PENDING, pending))
                .advisors(a -> a.param(ChatMemory.CONVERSATION_ID, conversationId(user)))
                .call()
                .content();

        List<PendingBookingStore.Pending> created = List.copyOf(pending);

        // 把關一：只有真的建立了待確認掛號，才允許提到確認按鈕
        if (created.isEmpty() && reply != null && reply.contains("確認掛號")) {
            reply = "目前還沒有建立待確認的掛號。請告訴我要掛哪一診，例如「我想掛明天內科」，我會為您整理。";
        }
        // 把關二：回答不可出現診所沒有的科別
        if (unknownDepartmentIn(reply, departments).isPresent()) {
            reply = alert + "診所目前的門診科別有：" + String.join("、", departments)
                    + "。其他科別我沒有資料，請洽櫃台。";
        }
        boolean hideSources = !created.isEmpty()
                || SCHEDULE_INTENT.matcher(message).find()
                || (reply != null && reply.contains("沒有確切資料"));
        return new ChatOutcome(reply, created, hideSources ? List.of() : sources);
    }

    private static boolean isMyAppointmentsQuery(String message) {
        if (message == null || NOT_A_QUERY.matcher(message).find()) {
            return false;
        }
        if (MY_APPOINTMENT.matcher(message).find()) {
            return true;
        }
        return SELF.matcher(message).find()
                && BOOKING_WORDS.matcher(message).find()
                && QUERY_WORDS.matcher(message).find();
    }

    private static boolean isUnansweredFactQuestion(String message) {
        return message != null
                && !EMERGENCY.matcher(message).find()
                && !TOOL_TOPIC.matcher(message).find()
                && FACT_QUESTION.matcher(message).find();
    }

    /** 文字裡提到的、不在診所清單內的常見科別（找到第一個） */
    private static Optional<String> unknownDepartmentIn(String text, List<String> allowed) {
        if (text == null || allowed.isEmpty()) {
            return Optional.empty();
        }
        String rest = text;
        List<String> longestFirst = allowed.stream()
                .sorted(Comparator.comparingInt(String::length).reversed())
                .toList();
        for (String name : longestFirst) {
            rest = rest.replace(name, "");   // 先移除診所有的科別，避免「小兒科」被誤判成「兒科」
        }
        for (String name : COMMON_DEPARTMENTS) {
            if (rest.contains(name)) {
                return Optional.of(name);
            }
        }
        return Optional.empty();
    }

    /** markdown 標題轉成【標題】，其餘文字原樣保留 */
    private static String formatQuote(String text) {
        return Arrays.stream(text.split("\n"))
                .map(line -> line.startsWith("#")
                        ? "【" + line.replaceFirst("^#+\\s*", "").trim() + "】" : line)
                .collect(Collectors.joining("\n"))
                .trim();
    }

    private List<String> departmentList(CurrentUser user) {
        try {
            return scheduleClient.departments(user.authorization());
        } catch (RuntimeException e) {
            return List.of();
        }
    }
}