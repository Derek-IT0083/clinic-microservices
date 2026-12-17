package com.clinic.appointment_service.entity;

public class AppointmentStatus {
    private AppointmentStatus() {}

    public static final String PENDING = "PENDING";
    public static final String CONFIRMED = "CONFIRMED";
    public static final String REJECTED = "REJECTED";
    public static final String FAILED = "FAILED";
    public static final String CANCELLED = "CANCELLED";

}
