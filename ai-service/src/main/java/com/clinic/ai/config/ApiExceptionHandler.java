package com.clinic.ai.config;

import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.client.RestClientException;

@RestControllerAdvice
public class ApiExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

    /** 連不到 Ollama、或模型呼叫失敗時，回 503 而不是 500 */
    @ExceptionHandler(RestClientException.class)
    public ResponseEntity<Map<String, String>> modelUnavailable(RestClientException e) {
        log.warn("Model call failed: {}", e.getMessage());
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .body(Map.of("error", "AI 助理目前暫時無法使用，請稍後再試"));
    }
}