package com.chatqy.config;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import com.chatqy.generation.ContextOptions;

/** 生成阶段配置：上下文预算与 ChatClient。 */
@Configuration
public class GenerationConfig {

    @Bean
    public ContextOptions contextOptions(
            @Value("${chatqy.context.max-tokens:2000}") int maxTokens,
            @Value("${chatqy.context.max-chunks:5}") int maxChunks) {
        return new ContextOptions(maxTokens, maxChunks);
    }

    @Bean
    public ChatClient chatClient(ChatClient.Builder chatClientBuilder) {
        return chatClientBuilder.build();
    }
}