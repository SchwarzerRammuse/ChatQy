package com.chatqy.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import com.chatqy.retrieval.RetrievalOptions;

/** 检索默认参数配置，放在 application.yml 的 chatqy.retrieval 下。 */
@Configuration
public class RetrievalConfig {

    @Bean
    public RetrievalOptions retrievalOptions(
            @Value("${chatqy.retrieval.top-k:10}") int topK,
            @Value("${chatqy.retrieval.similarity-threshold:0.0}") double similarityThreshold,
            @Value("${chatqy.retrieval.keyword-top-k:30}") int keywordTopK,
            @Value("${chatqy.retrieval.rrf-k:60}") int rrfK) {
        return new RetrievalOptions(topK, similarityThreshold, keywordTopK, rrfK);
    }
}