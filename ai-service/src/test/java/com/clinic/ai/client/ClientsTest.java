package com.clinic.ai.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.clinic.ai.security.CurrentUser;
import com.clinic.ai.support.StubServer;
import com.clinic.ai.support.TestData;
import java.time.format.DateTimeParseException;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.HttpClientErrorException;

class ClientsTest {

    private static final String SCHEDULES = "[{\"id\":1,\"doctorId\":\"D1\",\"doctorName\":\"李小華\",\"workDate\":\"2026-12-17\","
            + "\"shiftType\":\"AFTERNOON\",\"department\":\"外科\",\"maxPatients\":15,\"availableSlots\":15,\"unknownField\":1},"
            + "{\"id\":2,\"doctorId\":\"D2\",\"doctorName\":\"王大明\",\"workDate\":\"2026-12-17\","
            + "\"shiftType\":\"MORNING\",\"department\":\"內科\",\"maxPatients\":20,\"availableSlots\":20}]";

    @Test
    void scheduleFindFiltersByDepartmentAndForwardsToken() {
        try (var server = new StubServer().on("GET", "/api/schedules", 200, SCHEDULES)) {
            var client = new ScheduleClient(TestData.props(server.url()));
            assertThat(client.find("2026-12-17", "外科", "Bearer tok")).extracting(ScheduleClient.ScheduleView::doctorName)
                    .containsExactly("李小華");
            assertThat(client.find("2026-12-17", null, "Bearer tok")).hasSize(2);
            assertThat(server.requests).contains("GET /api/schedules?date=2026-12-17");
            assertThat(server.authorizations).containsOnly("Bearer tok");
        }
    }

    @Test
    void scheduleFindRejectsMalformedDate() {
        try (var server = new StubServer()) {
            var client = new ScheduleClient(TestData.props(server.url()));
            assertThatThrownBy(() -> client.find("not-a-date", null, "Bearer tok")).isInstanceOf(DateTimeParseException.class);
            assertThat(server.requests).isEmpty();
        }
    }

    @Test
    void scheduleGetAndNotFound() {
        try (var server = new StubServer().on("GET", "/api/internal/schedules/6", 200,
                "{\"id\":6,\"doctorName\":\"王大明\",\"availableSlots\":19}")) {
            var client = new ScheduleClient(TestData.props(server.url()));
            assertThat(client.get(6, "Bearer tok").availableSlots()).isEqualTo(19);
            assertThatThrownBy(() -> client.get(99, "Bearer tok")).isInstanceOf(HttpClientErrorException.class);
        }
    }

    @Test
    void departmentsAreCached() {
        try (var server = new StubServer().on("GET", "/api/schedules/departments", 200, "[\"內科\",\"外科\"]")) {
            var client = new ScheduleClient(TestData.props(server.url()));
            assertThat(client.departments("Bearer tok")).containsExactly("內科", "外科");
            assertThat(client.departments("Bearer tok")).containsExactly("內科", "外科");
            assertThat(server.count("GET /api/schedules/departments")).isEqualTo(1);
        }
    }

    @Test
    void appointmentClientListsAndBooks() {
        try (var server = new StubServer()
                .on("GET", "/api/appointments/patient/L123456789", 200,
                        "[{\"id\":1,\"patientIdNumber\":\"L123456789\",\"scheduleId\":6,\"appointmentTime\":\"2026-12-10T10:00:00\",\"status\":\"CONFIRMED\"}]")
                .on("POST", "/api/appointments", 202, "{\"message\":\"ok\"}")) {
            var client = new AppointmentClient(TestData.props(server.url()));
            var list = client.byPatient("L123456789", "Bearer tok");
            assertThat(list).hasSize(1);
            assertThat(list.get(0).status()).isEqualTo("CONFIRMED");
            assertThat(client.book("L123456789", 6, "Bearer tok")).containsEntry("message", "ok");
            assertThat(server.requests).contains("POST /api/appointments?idNumber=L123456789&scheduleId=6");
        }
    }

    @Test
    void patientClientMapsUsernameToIdNumber() {
        try (var server = new StubServer().on("GET", "/api/internal/patients/by-username/patient01", 200,
                "{\"idNumber\":\"L123456789\"}")) {
            var client = new PatientClient(TestData.props(server.url()));
            assertThat(client.idNumberByUsername("patient01", "Bearer tok")).contains("L123456789");
            assertThat(client.idNumberByUsername("nobody", "Bearer tok")).isEmpty();   // 404 → 空
            assertThat(client.idNumberByUsername("bad name!", "Bearer tok")).isEmpty();   // 不合法的帳號不送出請求
            assertThat(client.idNumberByUsername(null, "Bearer tok")).isEmpty();
            assertThat(server.count("GET")).isEqualTo(2);
        }
    }

    @Test
    void identityServiceValidatesFormatAndCaches() {
        try (var server = new StubServer()
                .on("GET", "/api/internal/patients/by-username/patient01", 200, "{\"idNumber\":\"L123456789\"}")
                .on("GET", "/api/internal/patients/by-username/weird", 200, "{\"idNumber\":\"not-an-id\"}")) {
            var identity = new IdentityService(new PatientClient(TestData.props(server.url())));
            var user = TestData.USER;
            assertThat(identity.idNumberOf(user)).contains("L123456789");
            assertThat(identity.idNumberOf(user)).contains("L123456789");
            assertThat(server.count("GET")).isEqualTo(1);   // 第二次來自快取

            var weird = new CurrentUser("u2", "weird", "PATIENT", "Bearer tok");
            assertThat(identity.idNumberOf(weird)).isEmpty();   // 格式不是「字母 + 1 或 2 + 8 碼數字」
        }
    }
}