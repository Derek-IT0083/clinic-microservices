package com.clinic.ai.triage;

import com.clinic.ai.client.ScheduleClient;
import com.clinic.ai.config.ClinicProperties;
import com.clinic.ai.security.CurrentUser;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Service;

@Service
public class TriageService {

    private static final String UNKNOWN = "無法判定";
    private static final String BASE_DISCLAIMER = "僅供參考，非醫療診斷。";
    private static final String HIGH_DISCLAIMER =
            BASE_DISCLAIMER + " 若症狀嚴重或持續惡化，請立即就醫或撥打 119。";

    private final ChatClient triageClient;
    private final ScheduleClient scheduleClient;
    private final ClinicProperties props;
    private final Resource triagePrompt;

    public TriageService(@Qualifier("triageClient") ChatClient triageClient,
                         ScheduleClient scheduleClient,
                         ClinicProperties props,
                         @Value("${ai.prompts.triage}") Resource triagePrompt) {
        this.triageClient = triageClient;
        this.scheduleClient = scheduleClient;
        this.props = props;
        this.triagePrompt = triagePrompt;
    }

    public TriageResponse triage(CurrentUser user, String symptoms) {
        List<String> departments = scheduleClient.departments(user.authorization());

        TriageModelOutput out = triageClient.prompt()
                .system(s -> s.text(triagePrompt)
                        .param("clinicName", props.name())
                        .param("today", LocalDate.now(ZoneId.of("Asia/Taipei")).toString())
                        .param("departments", String.join("、", departments)))
                .user(u -> u.text("{symptoms}").param("symptoms", symptoms))
                .call()
                .entity(TriageModelOutput.class);   // 自動轉成 record

        // 第二道防線：即使提示要求只能從清單選，仍然在程式裡驗證
        String dept = (out.suggestedDepartment() != null && departments.contains(out.suggestedDepartment()))
                ? out.suggestedDepartment() : UNKNOWN;

        Urgency urgency = out.urgency() != null ? out.urgency() : Urgency.MEDIUM;
        String disclaimer = urgency == Urgency.HIGH ? HIGH_DISCLAIMER : BASE_DISCLAIMER;
        return new TriageResponse(dept, urgency, out.reason(), disclaimer);
    }
}