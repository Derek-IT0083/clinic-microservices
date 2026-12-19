package com.clinic.appointment_service.config;

import io.swagger.v3.oas.annotations.OpenAPIDefinition;
import io.swagger.v3.oas.annotations.enums.SecuritySchemeType;
import io.swagger.v3.oas.annotations.info.Info;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.security.SecurityScheme;
import io.swagger.v3.oas.annotations.servers.Server;
import org.springframework.context.annotation.Configuration;

@Configuration
@OpenAPIDefinition(
        info = @Info(title = "Appointment Service API", version = "m3",
                description = "掛號：建立（非同步，回 202）、查詢、取消；員工查詢（/staff）限 STAFF。"),
        servers = @Server(url = "/", description = "Gateway（與本頁同一個來源）"),
        security = @SecurityRequirement(name = "bearerAuth"))
@SecurityScheme(name = "bearerAuth", type = SecuritySchemeType.HTTP,
        scheme = "bearer", bearerFormat = "JWT",
        description = "貼上 Keycloak 取得的 access_token，不要加 Bearer 字樣")

public class OpenApiConfig {
    
}
