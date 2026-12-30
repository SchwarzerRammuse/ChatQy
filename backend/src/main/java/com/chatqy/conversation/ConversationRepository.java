package com.chatqy.conversation;

import java.util.List;
import java.util.Optional;

import com.chatqy.debug.DebugTrace;
import com.chatqy.generation.Citation;
import com.chatqy.generation.TokenUsage;

/** 会话与聊天记录持久化接口。 */
public interface ConversationRepository {

    long createConversation(long userId, Long personaMemberId, String personaSender, String title);

    Optional<ConversationRecord> findConversation(long conversationId);

    List<ConversationRecord> listConversationsByUser(long userId);

    void touchConversation(long conversationId);

    /** 只在标题为空时写入，用于把首条问题作为会话标题。 */
    void setTitleIfBlank(long conversationId, String title);

    default void updateTitle(long conversationId, String title) {
        throw new UnsupportedOperationException("updateTitle 未实现");
    }

    /** 更新会话级调试模式开关。 */
    default void updateDebugEnabled(long conversationId, boolean enabled) {
        throw new UnsupportedOperationException("updateDebugEnabled 未实现");
    }

    default void deleteConversation(long conversationId) {
        throw new UnsupportedOperationException("deleteConversation 未实现");
    }

    long insertUserMessage(long conversationId, String content);

    long insertAssistantMessage(
            long conversationId,
            String content,
            List<Citation> citations,
            TokenUsage usage,
            String model,
            long latencyMs);

    /** 带调试链路的助手消息写入；默认实现忽略调试链路，方便旧测试替身兼容。 */
    default long insertAssistantMessage(
            long conversationId,
            String content,
            List<Citation> citations,
            TokenUsage usage,
            String model,
            long latencyMs,
            DebugTrace debugTrace) {
        return insertAssistantMessage(conversationId, content, citations, usage, model, latencyMs);
    }

    List<ChatMessageRecord> listMessages(long conversationId);

    /** 返回最近 limit 条消息，按时间正序；默认实现便于测试替身复用。 */
    default List<ChatMessageRecord> listRecentMessages(long conversationId, int limit) {
        if (limit <= 0) {
            throw new IllegalArgumentException("limit 必须大于 0");
        }
        List<ChatMessageRecord> all = listMessages(conversationId);
        if (all.size() <= limit) {
            return all;
        }
        return List.copyOf(all.subList(all.size() - limit, all.size()));
    }

    default long sumTokensByConversation(long conversationId) {
        return 0L;
    }

    default long sumTokensByUser(long userId) {
        return 0L;
    }
}