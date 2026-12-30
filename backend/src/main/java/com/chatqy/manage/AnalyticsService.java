package com.chatqy.manage;

import java.util.List;

import org.springframework.stereotype.Service;

import com.chatqy.conversation.ChatMessageRecord;
import com.chatqy.conversation.ConversationRepository;

/** 管理端数据分析服务。 */
@Service
public class AnalyticsService {

    private final AnalyticsRepository repository;
    private final ConversationRepository conversationRepository;

    public AnalyticsService(AnalyticsRepository repository, ConversationRepository conversationRepository) {
        this.repository = repository;
        this.conversationRepository = conversationRepository;
    }

    public AnalyticsOverview overview() {
        return repository.overview();
    }

    public List<TokenByDay> tokenByDay(int limit) {
        return repository.tokenByDay(limit);
    }

    public List<TokenByUser> tokenByUser() {
        return repository.tokenByUser();
    }

    public List<TokenByModel> tokenByModel() {
        return repository.tokenByModel();
    }

    public List<AdminConversation> listConversations(int limit) {
        return repository.listConversations(limit);
    }

    public List<ChatMessageRecord> listConversationMessages(long conversationId) {
        if (conversationId <= 0) {
            throw new IllegalArgumentException("conversationId 必须大于 0");
        }
        conversationRepository.findConversation(conversationId)
                .orElseThrow(() -> new ManageResourceNotFoundException("会话不存在: " + conversationId));
        return conversationRepository.listMessages(conversationId);
    }
}