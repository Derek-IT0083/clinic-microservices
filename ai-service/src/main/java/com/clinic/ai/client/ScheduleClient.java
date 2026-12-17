package com.clinic.ai.client;

import com.clinic.ai.config.ClinicProperties;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

@Component
public class ScheduleClient {

    /** 欄位對應 DoctorSchedule 實體；未知欄位一律忽略 */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ScheduleView(Long id, String doctorId, String doctorName, String workDate,
                               String startTime, String endTime, String shiftType,
                               String department, Integer maxPatients, Integer availableSlots) {}

    private static final Duration CACHE_TTL = Duration.ofMinutes(5);

    private final RestClient rest;
    private volatile List<String> cachedDepartments = List.of();
    private volatile long cachedAt = 0;

    public ScheduleClient(ClinicProperties props) {
        this.rest = RestClient.builder().baseUrl(props.services().scheduleUrl()).build();
    }

    /** 查某天的排班，再依科別過濾（既有端點沒有科別參數） */
    public List<ScheduleView> find(String date, String department, String authorization) {
        String safeDate = LocalDate.parse(date).toString();
        List<ScheduleView> all = rest.get()
                .uri(u -> u.path("/api/schedules").queryParam("date", safeDate).build())
                .headers(h -> auth(h, authorization))
                .retrieve()
                .body(new ParameterizedTypeReference<List<ScheduleView>>() {});
        if (all == null) {
            return List.of();
        }
        return all.stream()
                .filter(s -> department == null || department.equalsIgnoreCase(s.department()))
                .toList();
    }

    /** 內部端點：依排班 ID 查詳細資料（掛號前驗證、查預約時補上醫師與日期） */
    public ScheduleView get(long scheduleId, String authorization) {
        return rest.get()
                .uri("/api/internal/schedules/{id}", scheduleId)
                .headers(h -> auth(h, authorization))
                .retrieve()
                .body(ScheduleView.class);
    }

    /** 今天起有排班的科別，快取 5 分鐘 */
    public synchronized List<String> departments(String authorization) {
        boolean fresh = System.currentTimeMillis() - cachedAt < CACHE_TTL.toMillis();
        if (fresh && !cachedDepartments.isEmpty()) {
            return cachedDepartments;
        }
        List<String> list = rest.get()
                .uri("/api/schedules/departments")
                .headers(h -> auth(h, authorization))
                .retrieve()
                .body(new ParameterizedTypeReference<List<String>>() {});
        cachedDepartments = list == null ? List.of() : List.copyOf(list);
        cachedAt = System.currentTimeMillis();
        return cachedDepartments;
    }

    private static void auth(HttpHeaders h, String authorization) {
        if (authorization != null) {
            h.set(HttpHeaders.AUTHORIZATION, authorization);
        }
    }
}