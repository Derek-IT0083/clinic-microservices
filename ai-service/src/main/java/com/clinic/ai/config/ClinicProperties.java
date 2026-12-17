package com.clinic.ai.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("clinic")
public record ClinicProperties(String name, Services services) {
    public record Services(String scheduleUrl, String appointmentUrl, String patientUrl) {}
}