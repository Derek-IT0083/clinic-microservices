package com.clinic.ai.triage;

import com.clinic.ai.security.CurrentUser;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;


@Tag(name = "症狀分診", description = "依症狀建議門診科別（限定目前有排班的科別）")
@RestController
@RequestMapping("/api/ai")
public class TriageController {

    public record TriageRequest(@NotBlank @Size(max = 1000) String symptoms) {}

    private final TriageService triageService;

    public TriageController(TriageService triageService) {
        this.triageService = triageService;
    }

    @Operation(summary = "症狀分診（科別限定在有排班的科別）")
    @PostMapping("/triage")
    public TriageResponse triage(@Valid @RequestBody TriageRequest req,
                                 @AuthenticationPrincipal Jwt jwt) {
        CurrentUser user = CurrentUser.from(jwt);
        try {
            return triageService.triage(user, req.symptoms());
        } catch (RuntimeException e) {
            // 模型輸出無法解析成 record，或下游服務暫時失敗
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,
                    "分診服務暫時無法使用，請稍後再試");
        }
    }
}