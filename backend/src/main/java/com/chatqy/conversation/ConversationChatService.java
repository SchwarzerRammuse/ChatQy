package com.chatqy.conversation;

import java.util.List;
import java.util.Objects;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import com.chatqy.generation.AnswerGenerator;
import com.chatqy.generation.ChatAnswer;
import com.chatqy.generation.ChatHistoryMessage;
import com.chatqy.generation.ChatStreamEvent;
import com.chatqy.member.GroupMember;
import com.chatqy.member.MemberLookup;
import com.chatqy.memory.MemoryOptions;
import com.chatqy.retrieval.SpeakerScope;
import com.chatqy.runtime.EffectiveParams;
import com.chatqy.runtime.RuntimeParamProvider;

import reactor.core.publisher.Flux;
import reactor.core.scheduler.Schedulers;

/**
 * 面向会话的问答服务：负责会话创建、归属校验、token 配额检查、每轮消息落库，再委托生成服务调用 RAG。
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
    private final RuntimeParamProvider runtimeParams;
    private final MemberLookup memberLookup;
    private final MemoryOptions memoryOptions;

    @Autowired
    public ConversationChatService(
            ConversationRepository repository,
            AnswerGenerator answerGenerator,
            RuntimeParamProvider runtimeParams,
            MemberLookup memberLookup,
            MemoryOptions memoryOptions) {
        this.repository = Objects.requireNonNull(repository, "repository 不能为空");
        this.answerGenerator = Objects.requireNonNull(answerGenerator, "answerGenerator 不能为空");
        this.runtimeParams = Objects.requireNonNull(runtimeParams, "runtimeParams 不能为空");
        this.memberLookup = Objects.requireNonNull(memberLookup, "memberLookup 不能为空");
        this.memoryOptions = Objects.requireNonNull(memoryOptions, "memoryOptions 不能为空");
    }

    /** 兼容旧测试/调用：使用默认短期记忆参数。 */
    public ConversationChatService(
            ConversationRepository repository,
            AnswerGenerator answerGenerator,
            RuntimeParamProvider runtimeParams,
            MemberLookup memberLookup) {
        this(repository, answerGenerator, runtimeParams, memberLookup, MemoryOptions.defaults());
    }

    public long createConversation(long userId, Long personaMemberId, String title) {
        if (userId <= 0) {
            throw new IllegalArgumentException("userId 必须大于 0");
        }
        if (personaMemberId != null && personaMemberId <= 0) {
            throw new IllegalArgumentException("personaMemberId 必须大于 0");
        }
        Long storedMemberId = null;
        String personaSender = null;
        if (personaMemberId != null) {
            GroupMember member = memberLookup.findSelectableMember(personaMemberId)
                    .orElseThrow(() -> new IllegalArgumentException(
                            "群友不存在或尚未映射任何语料发言人: " + personaMemberId));
            storedMemberId = member.id();
            personaSender = truncate(member.name(), MAX_PERSONA_LENGTH);
        }
        return repository.createConversation(
                userId,
                storedMemberId,
                personaSender,
                blankToNull(truncate(title, MAX_TITLE_LENGTH)));
    }

    public ConversationRecord getConversation(long conversationId) {
        return loadConversation(conversationId);
    }

    /** 普通用户只能访问自己的会话；不存在或不属于当前用户都按 404 处理，避免泄露他人会话是否存在。 */
    public ConversationRecord getOwnedConversation(long conversationId, long userId) {
        if (userId <= 0) {
            throw new IllegalArgumentException("userId 必须大于 0");
        }
        ConversationRecord conversation = loadConversation(conversationId);
        if (conversation.userId() != userId) {
            throw new ConversationNotFoundException("会话不存在: " + conversationId);
        }
        return conversation;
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

    public List<ChatMessageRecord> listMessagesForUser(long conversationId, long userId) {
        getOwnedConversation(conversationId, userId);
        return repository.listMessages(conversationId);
    }

    public ConversationRecord renameConversation(long conversationId, long userId, String title) {
        getOwnedConversation(conversationId, userId);
        String normalizedTitle = validateTitle(title);
        repository.updateTitle(conversationId, normalizedTitle);
        return loadConversation(conversationId);
    }

    public ConversationRecord setDebugEnabled(long conversationId, long userId, boolean enabled) {
        getOwnedConversation(conversationId, userId);
        repository.updateDebugEnabled(conversationId, enabled);
        return loadConversation(conversationId);
    }

    public void deleteConversation(long conversationId, long userId) {
        getOwnedConversation(conversationId, userId);
        repository.deleteConversation(conversationId);
    }

    /** 同步一轮问答并落库（不做归属校验，供内部/测试使用）。 */
    public ChatExchange ask(long conversationId, String question) {
        String trimmedQuestion = validateQuestion(question);
        ConversationRecord conversation = loadConversation(conversationId);
        return askInternal(conversation, trimmedQuestion, true);
    }

    public ChatExchange askForUser(long conversationId, long userId, String question) {
        return askForUser(conversationId, userId, question, false);
    }

    public ChatExchange askForUser(long conversationId, long userId, String question, boolean debugAllowed) {
        String trimmedQuestion = validateQuestion(question);
        ConversationRecord conversation = getOwnedConversation(conversationId, userId);
        return askInternal(conversation, trimmedQuestion, debugAllowed);
    }

    /** 流式一轮问答：用户消息先落库，流结束后再把最终回答和用量落库。 */
    public Flux<ConversationStreamEvent> stream(long conversationId, String question) {
        String trimmedQuestion = validateQuestion(question);
        ConversationRecord conversation = loadConversation(conversationId);
        return streamInternal(conversation, trimmedQuestion, true);
    }

    public Flux<ConversationStreamEvent> streamForUser(long conversationId, long userId, String question) {
        return streamForUser(conversationId, userId, question, false);
    }

    public Flux<ConversationStreamEvent> streamForUser(
            long conversationId, long userId, String question, boolean debugAllowed) {
        String trimmedQuestion = validateQuestion(question);
        ConversationRecord conversation = getOwnedConversation(conversationId, userId);
        return streamInternal(conversation, trimmedQuestion, debugAllowed);
    }

    private ChatExchange askInternal(ConversationRecord conversation, String rawQuestion, boolean allowDebug) {
        String trimmedQuestion = validateQuestion(rawQuestion);
        EffectiveParams params = runtimeParams.resolve(conversation.id());
        checkQuota(conversation, params);
        List<ChatHistoryMessage> history = loadRecentHistory(conversation);
        long userMessageId = persistUserMessage(conversation, trimmedQuestion);
        boolean debug = allowDebug && conversation.debugEnabled();

        ChatAnswer answer = answerGenerator.answer(
                conversation.personaSender(),
                resolveSpeakerScopes(conversation),
                trimmedQuestion,
                params.toGenerationParams(),
                history,
                debug);
        long assistantMessageId = persistAssistantMessage(conversation.id(), answer);
        log.info("会话 {} 问答落库：userMessageId={}，assistantMessageId={}",
                conversation.id(), userMessageId, assistantMessageId);
        return new ChatExchange(conversation.id(), userMessageId, assistantMessageId, answer);
    }

    private Flux<ConversationStreamEvent> streamInternal(
            ConversationRecord conversation, String rawQuestion, boolean allowDebug) {
        String trimmedQuestion = validateQuestion(rawQuestion);
        EffectiveParams params = runtimeParams.resolve(conversation.id());
        checkQuota(conversation, params);
        List<ChatHistoryMessage> history = loadRecentHistory(conversation);
        long userMessageId = persistUserMessage(conversation, trimmedQuestion);
        boolean debug = allowDebug && conversation.debugEnabled();

        return answerGenerator
                .stream(
                        conversation.personaSender(),
                        resolveSpeakerScopes(conversation),
                        trimmedQuestion,
                        params.toGenerationParams(),
                        history,
                        debug)
                // 流结束时要执行 JDBC 写库，切到 boundedElastic，避免占用 Reactor/NIO 线程
                .publishOn(Schedulers.boundedElastic())
                .map(event -> mapStreamEvent(conversation.id(), userMessageId, event));
    }

    /**
     * 读取当前问题落库之前的最近历史消息（最多 maxTurns 轮 = maxTurns*2 条），按时间正序。
     * 只带 role=user/assistant 且正文非空的消息；当前问题本身不放进历史。
     */
    private List<ChatHistoryMessage> loadRecentHistory(ConversationRecord conversation) {
        int limit = memoryOptions.maxTurns() * 2;
        List<ChatMessageRecord> recent = repository.listRecentMessages(conversation.id(), limit);
        if (recent == null || recent.isEmpty()) {
            return List.of();
        }
        return recent.stream()
                .filter(Objects::nonNull)
                .filter(message -> "user".equals(message.role()) || "assistant".equals(message.role()))
                .filter(message -> message.content() != null && !message.content().isBlank())
                .map(message -> new ChatHistoryMessage(message.role(), message.content()))
                .toList();
    }

    /**
     * 通用会话返回 null（全库检索）；带人设会话返回该群友映射的 (corpus_id, speaker) 列表，
     * 即使列表为空也不能回退全库，避免串台。
     */
    private List<SpeakerScope> resolveSpeakerScopes(ConversationRecord conversation) {
        if (conversation.personaMemberId() == null) {
            return null;
        }
        return memberLookup.findSpeakerScopes(conversation.personaMemberId());
    }

    private void checkQuota(ConversationRecord conversation, EffectiveParams params) {
        if (params.userMaxTokens() > 0) {
            long used = repository.sumTokensByUser(conversation.userId());
            if (used >= params.userMaxTokens()) {
                throw new TokenQuotaExceededException(
                        "当前用户累计 token 用量已达上限（" + used + "/" + params.userMaxTokens() + "）");
            }
        }
        if (params.conversationMaxTokens() > 0) {
            long used = repository.sumTokensByConversation(conversation.id());
            if (used >= params.conversationMaxTokens()) {
                throw new TokenQuotaExceededException(
                        "当前会话累计 token 用量已达上限（" + used + "/" + params.conversationMaxTokens() + "）");
            }
        }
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
                answer.latencyMs(),
                answer.debugTrace());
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

    private static String validateTitle(String title) {
        if (title == null || title.isBlank()) {
            throw new IllegalArgumentException("会话标题不能为空");
        }
        return truncate(title, MAX_TITLE_LENGTH);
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