package com.clinic.schedule_service.config;

import io.swagger.v3.oas.annotations.OpenAPIDefinition;
import io.swagger.v3.oas.annotations.enums.SecuritySchemeType;
import io.swagger.v3.oas.annotations.info.Info;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.security.SecurityScheme;
import io.swagger.v3.oas.annotations.servers.Server;
import org.springframework.context.annotation.Configuration;

@Configuration
@OpenAPIDefinition(
        info = @Info(title = "Schedule Service API", version = "m3",
                description = "排班查詢（PATIENT、STAFF 可查，新增限 STAFF）。"),
        servers = @Server(url = "/", description = "Gateway（與本頁同一個來源）"),
        security = @SecurityRequirement(name = "bearerAuth"))
@SecurityScheme(name = "bearerAuth", type = SecuritySchemeType.HTTP,
        scheme = "bearer", bearerFormat = "JWT",
        description = "貼上 Keycloak 取得的 access_token，不要加 Bearer 字樣")

public class OpenApiConfig {
    
}
