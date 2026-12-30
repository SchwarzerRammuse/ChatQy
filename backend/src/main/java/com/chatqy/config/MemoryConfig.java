package com.chatqy.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import com.chatqy.memory.MemoryOptions;

/** 短期记忆默认参数配置，放在 application.yml 的 chatqy.memory 下。 */
@Configuration
public class MemoryConfig {

    @Bean
    public MemoryOptions memoryOptions(
            @Value("${chatqy.memory.max-turns:6}") int maxTurns,
            @Value("${chatqy.memory.max-tokens:1200}") int maxTokens) {
        return new MemoryOptions(maxTurns, maxTokens);
    }
}