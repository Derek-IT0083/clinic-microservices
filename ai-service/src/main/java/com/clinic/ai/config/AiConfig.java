package com.clinic.ai.config;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.advisor.MessageChatMemoryAdvisor;
import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.ai.chat.memory.InMemoryChatMemoryRepository;
import org.springframework.ai.chat.memory.MessageWindowChatMemory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class AiConfig {

    @Bean
    ChatMemory chatMemory() {
        return MessageWindowChatMemory.builder()
                .chatMemoryRepository(new InMemoryChatMemoryRepository())
                .maxMessages(6)          // 每位使用者只保留最近 6 則，控制 token 成本
                .build();
    }

    /** 諮詢助理：有記憶，之後會加上工具 */
    @Bean
    @Qualifier("chatClient")
    ChatClient chatClient(ChatClient.Builder builder, ChatMemory memory) {
        return builder
                .defaultAdvisors(MessageChatMemoryAdvisor.builder(memory).build())
                .build();
    }

    /** 分診：無記憶、無工具，每次都是獨立的一次判斷 */
    @Bean
    @Qualifier("triageClient")
    ChatClient triageClient(ChatClient.Builder builder) {
        return builder.build();
    }
}