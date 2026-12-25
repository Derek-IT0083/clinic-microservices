package com.clinic.appointment_service.dto;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class ApiResponseTest {

    @Test
    void successAndErrorFactories() {
        var ok = ApiResponse.success("done", 42);
        assertThat(ok.getStatus()).isEqualTo(200);
        assertThat(ok.getMessage()).isEqualTo("done");
        assertThat(ok.getData()).isEqualTo(42);

        var err = ApiResponse.<String>error(404, "missing");
        assertThat(err.getStatus()).isEqualTo(404);
        assertThat(err.getData()).isNull();
    }

    @Test
    void settersWork() {
        var r = new ApiResponse<String>(1, "a", "b");
        r.setStatus(2);
        r.setMessage("c");
        r.setData("d");
        assertThat(r.getStatus()).isEqualTo(2);
        assertThat(r.getMessage()).isEqualTo("c");
        assertThat(r.getData()).isEqualTo("d");
    }
}