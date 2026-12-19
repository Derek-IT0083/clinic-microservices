package com.clinic.api_gateway;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.convert.converter.Converter;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.reactive.EnableWebFluxSecurity;
import org.springframework.security.config.web.server.ServerHttpSecurity;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.ReactiveJwtAuthenticationConverter;
import org.springframework.security.web.server.SecurityWebFilterChain;

import reactor.core.publisher.Flux;

import java.util.Collection;
import java.util.List;
import java.util.Map;

@Configuration
@EnableWebFluxSecurity
public class SecurityConfig {

    @Bean
    public SecurityWebFilterChain securityFilterChain(ServerHttpSecurity http) {
        http
            .csrf(ServerHttpSecurity.CsrfSpec::disable)
            .authorizeExchange(ex -> ex
                .pathMatchers("/swagger-ui.html", "/swagger-ui/**", "/v3/api-docs/**","/webjars/**", "/docs/**", "/actuator/health").permitAll()
                
                // 內部 API 一律拒絕（雙重保護）
                .pathMatchers("/api/internal/**").denyAll()

                // 員工專用（要放在 /api/appointments/** 之前）
                .pathMatchers("/api/appointments/staff/**").hasRole("STAFF")

                // 掛號相關：病患與員工都可
                .pathMatchers("/api/appointments/**").hasAnyRole("PATIENT", "STAFF")

                // 排班：查詢兩種角色皆可，新增限員工
                .pathMatchers(HttpMethod.GET, "/api/schedules/**").hasAnyRole("PATIENT", "STAFF")
                .pathMatchers(HttpMethod.POST, "/api/schedules/**").hasRole("STAFF")

                // 知識庫管理：僅員工
                .pathMatchers("/api/ai/knowledge/**").hasRole("STAFF")


                // AI 助理：病患與員工都可
                .pathMatchers("/api/ai/**").hasAnyRole("PATIENT", "STAFF")

                // 病患資料管理：僅員工
                .pathMatchers("/api/patients/**").hasRole("STAFF")

                // 其餘一律拒絕
                .anyExchange().denyAll()
            )
            .oauth2ResourceServer(o -> o.jwt(j -> j.jwtAuthenticationConverter(jwtConverter())));
        return http.build();
    }

    // 把 Keycloak 的 realm_access.roles 轉成 ROLE_xxx
    private ReactiveJwtAuthenticationConverter jwtConverter() {
        ReactiveJwtAuthenticationConverter converter = new ReactiveJwtAuthenticationConverter();
        Converter<Jwt, Flux<GrantedAuthority>> roles = jwt -> {
            Object realmAccess = jwt.getClaim("realm_access");
            if (realmAccess instanceof Map<?, ?> map && map.get("roles") instanceof Collection<?> list) {
                return Flux.fromIterable(list).map(r -> (GrantedAuthority)
                        new SimpleGrantedAuthority("ROLE_" + r));
            }
            return Flux.fromIterable(List.<GrantedAuthority>of());
        };
        converter.setJwtGrantedAuthoritiesConverter(roles);
        return converter;
    }

}