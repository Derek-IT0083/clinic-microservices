package com.clinic.ai.chat;

import com.clinic.ai.security.CurrentUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.Map;
import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "對話")
@RestController
@RequestMapping("/api/ai/chat")
public class ConversationController {

    private final ChatMemory chatMemory;

    public ConversationController(ChatMemory chatMemory) {
        this.chatMemory = chatMemory;
    }

    @Operation(summary = "開新對話", description = "清除目前登入者的對話記憶，只影響自己的對話")
    @DeleteMapping("/memory")
    public Map<String, Object> reset(@Parameter(hidden = true) @AuthenticationPrincipal Jwt jwt) {
        chatMemory.clear(ChatService.conversationId(CurrentUser.from(jwt)));
        return Map.of("cleared", true);
    }
}