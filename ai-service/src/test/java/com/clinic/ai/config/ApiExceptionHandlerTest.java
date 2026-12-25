package com.clinic.ai.config;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClientException;

class ApiExceptionHandlerTest {

    @Test
    void modelFailureReturns503WithoutLeakingDetails() {
        var resp = new ApiExceptionHandler().modelUnavailable(new RestClientException("secret internal detail"));
        assertThat(resp.getStatusCode().value()).isEqualTo(503);
        assertThat(resp.getBody().get("error")).doesNotContain("secret");
    }
}