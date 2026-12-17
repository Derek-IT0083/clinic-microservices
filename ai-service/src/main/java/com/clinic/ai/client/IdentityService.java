package com.clinic.ai.client;

import com.clinic.ai.security.CurrentUser;
import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

@Component
public class IdentityService {

    private static final Pattern ID_NUMBER = Pattern.compile("^[A-Z][12][0-9]{8}$");
    private static final long TTL_MS = Duration.ofMinutes(10).toMillis();

    private record Entry(String idNumber, long at) {}

    private final ConcurrentHashMap<String, Entry> cache = new ConcurrentHashMap<>();
    private final PatientClient patientClient;

    public IdentityService(PatientClient patientClient) {
        this.patientClient = patientClient;
    }

    /** 登入者 → 身分證號。只信任 Token 與 patient-service 的對照，不接受任何外部輸入。 */
    public Optional<String> idNumberOf(CurrentUser user) {
        Entry e = cache.get(user.id());
        if (e != null && System.currentTimeMillis() - e.at() < TTL_MS) {
            return Optional.of(e.idNumber());
        }
        Optional<String> found = patientClient
                .idNumberByUsername(user.username(), user.authorization())
                .filter(s -> ID_NUMBER.matcher(s).matches());
        found.ifPresent(v -> cache.put(user.id(), new Entry(v, System.currentTimeMillis())));
        return found;
    }
}