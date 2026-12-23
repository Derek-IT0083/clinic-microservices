package com.clinic.ai.support;

import com.clinic.ai.client.AppointmentClient;
import com.clinic.ai.client.ScheduleClient;
import com.clinic.ai.config.ClinicProperties;
import com.clinic.ai.security.CurrentUser;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import org.springframework.security.oauth2.jwt.Jwt;

public final class TestData {

    private TestData() {}

    public static final CurrentUser USER = new CurrentUser("u1", "patient01", "PATIENT", "Bearer tok");

    public static ClinicProperties props(String url) {
        return new ClinicProperties("示範診所", new ClinicProperties.Services(url, url, url));
    }

    public static LocalDate today() {
        return LocalDate.now(ZoneId.of("Asia/Taipei"));
    }

    public static ScheduleClient.ScheduleView sv(long id, String doctor, String date, String shift,
                                                 String dept, int slots) {
        return new ScheduleClient.ScheduleView(id, "D" + id, doctor, date, null, null, shift, dept, 20, slots);
    }

    public static AppointmentClient.AppointmentView av(long id, long scheduleId, String time,
                                                       String status, String reason) {
        return new AppointmentClient.AppointmentView(id, scheduleId, time, status, reason);
    }

    public static Jwt jwt(String sub, String username, List<String> roles) {
        Jwt.Builder b = Jwt.withTokenValue("tok").header("alg", "none").subject(sub)
                .claim("preferred_username", username);
        if (roles != null) {
            b.claim("realm_access", java.util.Map.of("roles", roles));
        }
        return b.build();
    }
}