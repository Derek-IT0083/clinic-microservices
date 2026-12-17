package com.clinic.ai.client;

import com.clinic.ai.config.ClinicProperties;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.util.Optional;
import java.util.regex.Pattern;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

@Component
public class PatientClient {

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record IdNumberView(String idNumber) {}

    private static final Pattern USERNAME = Pattern.compile("^[A-Za-z0-9._@-]{1,64}$");

    private final RestClient rest;

    public PatientClient(ClinicProperties props) {
        this.rest = RestClient.builder().baseUrl(props.services().patientUrl()).build();
    }

    public Optional<String> idNumberByUsername(String username, String authorization) {
        if (username == null || !USERNAME.matcher(username).matches()) {
            return Optional.empty();
        }
        try {
            IdNumberView v = rest.get()
                    .uri("/api/internal/patients/by-username/{u}", username)
                    .header(HttpHeaders.AUTHORIZATION, authorization)
                    .retrieve()
                    .body(IdNumberView.class);
            return Optional.ofNullable(v).map(IdNumberView::idNumber);
        } catch (HttpClientErrorException.NotFound e) {
            return Optional.empty();
        }
    }
}