package com.chatqy.conversation;

import java.util.List;
import java.util.Objects;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import com.chatqy.generation.AnswerGenerator;
import com.chatqy.generation.ChatAnswer;
import com.chatqy.generation.ChatStreamEvent;

import reactor.core.publisher.Flux;
import reactor.core.scheduler.Schedulers;

/**
 * 面向会话的问答服务：负责会话创建、每轮用户消息与助手消息落库，再委托生成服务调用 RAG。
 *
 * <p>外部 LLM 调用和流式输出不包在数据库事务里，避免长事务占连接；
 * 用户消息先落库，助手回答完成后再写入回答、引用和 token 用量，并刷新会话更新时间。</p>
 */
@Service
public class ConversationChatService {

    private static final Logger log = LoggerFactory.getLogger(ConversationChatService.class);

    private static final int MAX_TITLE_LENGTH = 128;
    private static final int MAX_PERSONA_LENGTH = 128;

    private final ConversationRepository repository;
    private final AnswerGenerator answerGenerator;

    public ConversationChatService(ConversationRepository repository, AnswerGenerator answerGenerator) {
        this.repository = Objects.requireNonNull(repository, "repository 不能为空");
        this.answerGenerator = Objects.requireNonNull(answerGenerator, "answerGenerator 不能为空");
    }

    public long createConversation(long userId, long corpusId, String personaSender, String title) {
        if (userId <= 0) {
            throw new IllegalArgumentException("userId 必须大于 0");
        }
        if (corpusId <= 0) {
            throw new IllegalArgumentException("corpusId 必须大于 0");
        }
        return repository.createConversation(
                userId,
                corpusId,
                blankToNull(truncate(personaSender, MAX_PERSONA_LENGTH)),
                blankToNull(truncate(title, MAX_TITLE_LENGTH)));
    }

    public ConversationRecord getConversation(long conversationId) {
        return loadConversation(conversationId);
    }

    public List<ConversationRecord> listConversations(long userId) {
        if (userId <= 0) {
            throw new IllegalArgumentException("userId 必须大于 0");
        }
        return repository.listConversationsByUser(userId);
    }

    public List<ChatMessageRecord> listMessages(long conversationId) {
        loadConversation(conversationId);
        return repository.listMessages(conversationId);
    }

    /** 同步一轮问答并落库。 */
    public ChatExchange ask(long conversationId, String question) {
        String trimmedQuestion = validateQuestion(question);
        ConversationRecord conversation = loadConversation(conversationId);
        long userMessageId = persistUserMessage(conversation, trimmedQuestion);

        ChatAnswer answer = answerGenerator.answer(conversation.corpusId(), trimmedQuestion);
        long assistantMessageId = persistAssistantMessage(conversationId, answer);
        log.info("会话 {} 问答落库：userMessageId={}，assistantMessageId={}",
                conversationId, userMessageId, assistantMessageId);
        return new ChatExchange(conversationId, userMessageId, assistantMessageId, answer);
    }

    /** 流式一轮问答：用户消息先落库，流结束后再把最终回答和用量落库。 */
    public Flux<ConversationStreamEvent> stream(long conversationId, String question) {
        String trimmedQuestion = validateQuestion(question);
        ConversationRecord conversation = loadConversation(conversationId);
        long userMessageId = persistUserMessage(conversation, trimmedQuestion);

        return answerGenerator.stream(conversation.corpusId(), trimmedQuestion)
                // 流结束时要执行 JDBC 写库，切到 boundedElastic，避免占用 Reactor/NIO 线程
                .publishOn(Schedulers.boundedElastic())
                .map(event -> mapStreamEvent(conversationId, userMessageId, event));
    }

    private ConversationStreamEvent mapStreamEvent(
            long conversationId, long userMessageId, ChatStreamEvent event) {
        if (event instanceof ChatStreamEvent.Delta delta) {
            return new ConversationStreamEvent.Delta(delta.text());
        }
        ChatStreamEvent.Done done = (ChatStreamEvent.Done) event;
        ChatAnswer answer = done.answer();
        long assistantMessageId = persistAssistantMessage(conversationId, answer);
        log.info("会话 {} 流式问答落库：userMessageId={}，assistantMessageId={}",
                conversationId, userMessageId, assistantMessageId);
        return new ConversationStreamEvent.Done(
                new ChatExchange(conversationId, userMessageId, assistantMessageId, answer));
    }

    private long persistUserMessage(ConversationRecord conversation, String question) {
        long messageId = repository.insertUserMessage(conversation.id(), question);
        if (conversation.title() == null || conversation.title().isBlank()) {
            repository.setTitleIfBlank(conversation.id(), truncate(question, MAX_TITLE_LENGTH));
        }
        return messageId;
    }

    private long persistAssistantMessage(long conversationId, ChatAnswer answer) {
        long messageId = repository.insertAssistantMessage(
                conversationId,
                answer.answer(),
                answer.citations(),
                answer.usage(),
                answer.model(),
                answer.latencyMs());
        repository.touchConversation(conversationId);
        return messageId;
    }

    private ConversationRecord loadConversation(long conversationId) {
        if (conversationId <= 0) {
            throw new IllegalArgumentException("conversationId 必须大于 0");
        }
        return repository.findConversation(conversationId)
                .orElseThrow(() -> new ConversationNotFoundException("会话不存在: " + conversationId));
    }

    private static String validateQuestion(String question) {
        if (question == null || question.isBlank()) {
            throw new IllegalArgumentException("question 不能为空");
        }
        return question.trim();
    }

    private static String truncate(String value, int maxLength) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        if (trimmed.length() <= maxLength) {
            return trimmed;
        }
        return trimmed.substring(0, maxLength);
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }
}