package com.clinic.ai.client;

import com.clinic.ai.config.ClinicProperties;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.util.List;
import java.util.Map;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

@Component
public class AppointmentClient {

    /** 刻意不含 patientIdNumber，身分證號不外流 */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record AppointmentView(Long id, Long scheduleId, String appointmentTime,
                                  String status, String failReason) {}

    private final RestClient rest;

    public AppointmentClient(ClinicProperties props) {
        this.rest = RestClient.builder().baseUrl(props.services().appointmentUrl()).build();
    }

    public List<AppointmentView> byPatient(String idNumber, String authorization) {
        return rest.get()
                .uri("/api/appointments/patient/{id}", idNumber)
                .header(HttpHeaders.AUTHORIZATION, authorization)
                .retrieve()
                .body(new ParameterizedTypeReference<List<AppointmentView>>() {});
    }

    /** 沿用既有掛號 API（回 202，之後由訊息佇列非同步處理） */
    public Map<String, Object> book(String idNumber, long scheduleId, String authorization) {
        return rest.post()
                .uri(u -> u.path("/api/appointments")
                        .queryParam("idNumber", idNumber)
                        .queryParam("scheduleId", scheduleId).build())
                .header(HttpHeaders.AUTHORIZATION, authorization)
                .retrieve()
                .body(new ParameterizedTypeReference<Map<String, Object>>() {});
    }
}