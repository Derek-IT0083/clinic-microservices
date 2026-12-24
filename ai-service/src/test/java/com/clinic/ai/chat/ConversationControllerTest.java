package com.clinic.ai.chat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import com.clinic.ai.support.TestData;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.memory.ChatMemory;

class ConversationControllerTest {

    @Test
    void clearsOnlyTheCallersConversation() {
        ChatMemory memory = mock(ChatMemory.class);
        var controller = new ConversationController(memory);

        var result = controller.reset(TestData.jwt("u1", "patient01", List.of("PATIENT")));

        assertThat(result).containsEntry("cleared", true);
        verify(memory).clear("chat:u1");
    }
}
