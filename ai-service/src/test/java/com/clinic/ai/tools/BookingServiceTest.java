package com.clinic.ai.tools;

import static com.clinic.ai.support.TestData.av;
import static com.clinic.ai.support.TestData.sv;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.clinic.ai.client.AppointmentClient;
import com.clinic.ai.client.IdentityService;
import com.clinic.ai.client.ScheduleClient;
import com.clinic.ai.security.CurrentUser;
import com.clinic.ai.support.TestData;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class BookingServiceTest {

    private final ScheduleClient schedules = mock(ScheduleClient.class);
    private final AppointmentClient appointments = mock(AppointmentClient.class);
    private final IdentityService identity = mock(IdentityService.class);
    private final PendingBookingStore store = new PendingBookingStore();
    private final BookingService service = new BookingService(schedules, appointments, identity, store);
    private final CurrentUser user = TestData.USER;
    private final LocalDate date = TestData.today().plusDays(1);

    @BeforeEach
    void setUp() {
        when(identity.idNumberOf(user)).thenReturn(Optional.of("L123456789"));
        when(schedules.departments(anyString())).thenReturn(List.of("內科", "外科"));
    }

    private void sessions(ScheduleClient.ScheduleView... views) {
        when(schedules.find(eq(date.toString()), eq("內科"), anyString())).thenReturn(List.of(views));
    }

    private BookingService.Result prepare(String shift, String doctor) {
        return service.prepare(user, date, "內科", shift, doctor);
    }

    @Test
    void rejectsPastDate() {
        assertThat(service.prepare(user, TestData.today().minusDays(1), "內科", null, null).status())
                .isEqualTo(BookingService.Status.PAST_DATE);
    }

    @Test
    void requiresPatientMapping() {
        when(identity.idNumberOf(user)).thenReturn(Optional.empty());
        assertThat(prepare(null, null).status()).isEqualTo(BookingService.Status.NO_PATIENT);
    }

    @Test
    void rejectsUnknownDepartment() {
        var r = service.prepare(user, date, "骨科", null, null);
        assertThat(r.status()).isEqualTo(BookingService.Status.UNKNOWN_DEPARTMENT);
        assertThat(r.detail()).isEqualTo("內科、外科");
        assertThat(service.prepare(user, date, null, null, null).status())
                .isEqualTo(BookingService.Status.UNKNOWN_DEPARTMENT);
    }

    @Test
    void noSessionWhenFullOrEmpty() {
        sessions(sv(1, "王大明", date.toString(), "MORNING", "內科", 0));
        assertThat(prepare(null, null).status()).isEqualTo(BookingService.Status.NO_SESSION);
    }

    @Test
    void multipleSessionsAreListed() {
        sessions(sv(1, "王大明", date.toString(), "MORNING", "內科", 5),
                sv(2, "李小華", date.toString(), "AFTERNOON", "內科", 3));
        var r = prepare(null, null);
        assertThat(r.status()).isEqualTo(BookingService.Status.MULTIPLE);
        assertThat(r.detail()).contains("早診 王大明 醫師").contains("午診 李小華 醫師");
    }

    @Test
    void shiftAndDoctorFiltersNarrowToOne() {
        sessions(sv(1, "王大明", date.toString(), "MORNING", "內科", 5),
                sv(2, "李小華", date.toString(), "AFTERNOON", "內科", 3));
        var byShift = prepare("午診", null);
        assertThat(byShift.status()).isEqualTo(BookingService.Status.CREATED);
        assertThat(byShift.detail()).contains("午診").contains("李小華").contains("剩餘 3 名");
        assertThat(prepare(null, "王").detail()).contains("王大明");
    }

    @Test
    void createsPendingRecordOwnedByUser() {
        sessions(sv(1, "王大明", date.toString(), "MORNING", "內科", 5));
        var r = prepare(null, null);
        assertThat(r.status()).isEqualTo(BookingService.Status.CREATED);
        assertThat(r.pending()).isNotNull();
        assertThat(store.take(r.pending().pendingId(), "u1")).isPresent();
    }

    @Test
    void duplicateBookingIsRejected() {
        sessions(sv(1, "王大明", date.toString(), "MORNING", "內科", 5));
        when(appointments.byPatient(eq("L123456789"), anyString()))
                .thenReturn(List.of(av(9, 1, "2026-12-10T10:00:00", "CONFIRMED", null)));
        assertThat(prepare(null, null).status()).isEqualTo(BookingService.Status.DUPLICATE);
    }

    @Test
    void cancelledAppointmentDoesNotBlockRebooking() {
        sessions(sv(1, "王大明", date.toString(), "MORNING", "內科", 5));
        when(appointments.byPatient(eq("L123456789"), anyString()))
                .thenReturn(List.of(av(9, 1, "2026-12-10T10:00:00", "CANCELLED", null)));
        assertThat(prepare(null, null).status()).isEqualTo(BookingService.Status.CREATED);
    }

    @Test
    void downstreamFailureBecomesError() {
        when(schedules.departments(anyString())).thenThrow(new RuntimeException("down"));
        assertThat(prepare(null, null).status()).isEqualTo(BookingService.Status.ERROR);
    }

    @Test
    void shiftLabels() {
        assertThat(BookingService.labelOf("MORNING")).isEqualTo("早診");
        assertThat(BookingService.labelOf("AFTERNOON")).isEqualTo("午診");
        assertThat(BookingService.labelOf("EVENING")).isEqualTo("晚診");
        assertThat(BookingService.labelOf("X")).isEqualTo("X");
        assertThat(BookingService.labelOf(null)).isEmpty();
    }
}