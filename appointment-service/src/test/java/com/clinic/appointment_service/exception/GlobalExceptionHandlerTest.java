package com.clinic.appointment_service.exception;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class GlobalExceptionHandlerTest {

    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();

    @Test
    void businessErrorsBecome400() {
        var resp = handler.handleRuntimeException(new RuntimeException("此時段已額滿"));
        assertThat(resp.getStatusCode().value()).isEqualTo(400);
        assertThat(resp.getBody().getStatus()).isEqualTo(400);
        assertThat(resp.getBody().getMessage()).isEqualTo("此時段已額滿");
        assertThat(resp.getBody().getData()).isNull();
    }

    @Test
    void unexpectedErrorsBecome500() {
        var resp = handler.handleException(new Exception("boom"));
        assertThat(resp.getStatusCode().value()).isEqualTo(500);
        assertThat(resp.getBody().getMessage()).contains("系統內部錯誤");
    }
}