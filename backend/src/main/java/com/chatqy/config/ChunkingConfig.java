package com.chatqy.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import com.chatqy.importer.chunk.ChatChunker;
import com.chatqy.importer.chunk.ChunkingOptions;
import com.chatqy.importer.chunk.JtokkitTokenCounter;
import com.chatqy.importer.chunk.TokenCounter;

/**
 * 切片组件配置。参数放在 application.yml 的 chatqy.chunking 下，
 * 后面做导入服务或调整切分策略时只改配置，不把数字写死在业务代码里。
 */
@Configuration
public class ChunkingConfig {

    @Bean
    public ChunkingOptions chunkingOptions(
            @Value("${chatqy.chunking.session-gap-minutes:30}") int sessionGapMinutes,
            @Value("${chatqy.chunking.target-tokens:300}") int targetTokens,
            @Value("${chatqy.chunking.max-tokens:450}") int maxTokens,
            @Value("${chatqy.chunking.overlap-messages:2}") int overlapMessages,
            @Value("${chatqy.chunking.overlap-tokens:60}") int overlapTokens,
            @Value("${chatqy.chunking.quote-max-tokens:60}") int quoteMaxTokens) {
        return new ChunkingOptions(
                sessionGapMinutes,
                targetTokens,
                maxTokens,
                overlapMessages,
                overlapTokens,
                quoteMaxTokens);
    }

    @Bean
    public TokenCounter tokenCounter() {
        return new JtokkitTokenCounter();
    }

    @Bean
    public ChatChunker chatChunker(ChunkingOptions chunkingOptions, TokenCounter tokenCounter) {
        return new ChatChunker(tokenCounter, chunkingOptions);
    }
}