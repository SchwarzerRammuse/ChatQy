package com.chatqy.config;

import java.time.Duration;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import com.chatqy.rerank.RerankOptions;
import com.chatqy.rerank.RerankProperties;

/** rerank 服务与检索流水线参数配置，放在 application.yml 的 chatqy.rerank 下。 */
@Configuration
public class RerankConfig {

    @Bean
    public RerankProperties rerankProperties(
            @Value("${chatqy.rerank.base-url:https://api.siliconflow.cn/v1}") String baseUrl,
            @Value("${chatqy.rerank.api-key:${EMBEDDING_API_KEY:}}") String apiKey,
            @Value("${chatqy.rerank.model:BAAI/bge-reranker-v2-m3}") String model,
            @Value("${chatqy.rerank.connect-timeout-ms:5000}") long connectTimeoutMs,
            @Value("${chatqy.rerank.read-timeout-ms:30000}") long readTimeoutMs) {
        return new RerankProperties(
                baseUrl,
                apiKey,
                model,
                Duration.ofMillis(connectTimeoutMs),
                Duration.ofMillis(readTimeoutMs));
    }

    @Bean
    public RerankOptions rerankOptions(
            @Value("${chatqy.rerank.candidate-top-k:30}") int candidateTopK,
            @Value("${chatqy.rerank.top-n:5}") int topN,
            @Value("${chatqy.rerank.min-score:0.2}") double minScore) {
        return new RerankOptions(candidateTopK, topN, minScore);
    }
}