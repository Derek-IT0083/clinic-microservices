package com.clinic.ai.security;

import static org.assertj.core.api.Assertions.assertThat;

import com.clinic.ai.support.TestData;
import java.util.List;
import org.junit.jupiter.api.Test;

class CurrentUserTest {

    @Test
    void staffRoleWinsWhenBothPresent() {
        var u = CurrentUser.from(TestData.jwt("s1", "staff01", List.of("PATIENT", "STAFF")));
        assertThat(u.role()).isEqualTo("STAFF");
        assertThat(u.id()).isEqualTo("s1");
        assertThat(u.username()).isEqualTo("staff01");
        assertThat(u.authorization()).isEqualTo("Bearer tok");
    }

    @Test
    void patientAndUnknownRoles() {
        assertThat(CurrentUser.from(TestData.jwt("p1", "p", List.of("PATIENT"))).role()).isEqualTo("PATIENT");
        assertThat(CurrentUser.from(TestData.jwt("x", "x", List.of("OTHER"))).role()).isEqualTo("UNKNOWN");
        assertThat(CurrentUser.from(TestData.jwt("x", "x", null)).role()).isEqualTo("UNKNOWN");
    }
}