package com.chatqy.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import com.chatqy.importer.markdown.MarkdownChatParser;

@Configuration
public class ImporterConfig {

    @Bean
    public MarkdownChatParser markdownChatParser() {
        return new MarkdownChatParser();
    }
}