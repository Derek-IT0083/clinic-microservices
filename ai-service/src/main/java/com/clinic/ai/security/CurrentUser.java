package com.clinic.ai.security;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import org.springframework.security.oauth2.jwt.Jwt;

public record CurrentUser(String id, String username, String role, String authorization) {

    @SuppressWarnings("unchecked")
    public static CurrentUser from(Jwt jwt) {
        Map<String, Object> realmAccess = jwt.getClaim("realm_access");
        Collection<String> roles = realmAccess == null
                ? List.of() : (Collection<String>) realmAccess.getOrDefault("roles", List.of());
        String role = roles.contains("STAFF") ? "STAFF" : roles.contains("PATIENT") ? "PATIENT" : "UNKNOWN";
        return new CurrentUser(jwt.getSubject(), jwt.getClaimAsString("preferred_username"),
                role, "Bearer " + jwt.getTokenValue());
    }
}