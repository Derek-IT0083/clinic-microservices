package com.clinic.schedule_service.entity;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class DoctorScheduleTest {

    @Test
    void availableSlotsDefaultToMaxPatientsOnCreate() {
        DoctorSchedule s = new DoctorSchedule();
        s.setMaxPatients(20);
        s.prePersist();
        assertThat(s.getAvailableSlots()).isEqualTo(20);
    }

    @Test
    void explicitAvailableSlotsAreKept() {
        DoctorSchedule s = new DoctorSchedule();
        s.setMaxPatients(20);
        s.setAvailableSlots(5);
        s.prePersist();
        assertThat(s.getAvailableSlots()).isEqualTo(5);
    }
}