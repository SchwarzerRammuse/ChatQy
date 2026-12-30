package com.chatqy.conversation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.Test;

import com.chatqy.debug.DebugTrace;
import com.chatqy.generation.AnswerGenerator;
import com.chatqy.generation.ChatAnswer;
import com.chatqy.generation.ChatHistoryMessage;
import com.chatqy.generation.ChatStreamEvent;
import com.chatqy.generation.Citation;
import com.chatqy.generation.TokenUsage;
import com.chatqy.member.GroupMember;
import com.chatqy.member.MemberLookup;
import com.chatqy.memory.MemoryOptions;
import com.chatqy.retrieval.SpeakerScope;

import reactor.core.publisher.Flux;

class ConversationChatServiceTest {

    private static final ChatAnswer SAMPLE_ANSWER = new ChatAnswer(
            "周末去人民公园喝茶 [1]。",
            List.of(new Citation(
                    1, 101L, 7L, 1, "张三：周末大家去人民公园喝茶吧。",
                    List.of("张三"), LocalDateTime.of(2025, 5, 1, 15, 0),
                    LocalDateTime.of(2025, 5, 1, 15, 5), 0.72, 0.95)),
            new TokenUsage(120, 25, 145),
            "deepseek-chat",
            1500L,
            true);

    private static final long ZHANG_SAN_MEMBER_ID = 11L;

    private static MemberLookup memberLookup() {
        LocalDateTime now = LocalDateTime.of(2025, 1, 1, 0, 0);
        return new MemberLookup() {
            @Override
            public Optional<GroupMember> findSelectableMember(long memberId) {
                return memberId == ZHANG_SAN_MEMBER_ID
                        ? Optional.of(new GroupMember(ZHANG_SAN_MEMBER_ID, "张三", now, now))
                        : Optional.empty();
            }

            @Override
            public List<SpeakerScope> findSpeakerScopes(long memberId) {
                return memberId == ZHANG_SAN_MEMBER_ID
                        ? List.of(new SpeakerScope(7L, "张三"))
                        : List.of();
            }
        };
    }

    @Test
    void shouldCreateConversationFromMappedMemberAndUseFirstQuestionAsTitle() {
        InMemoryConversationRepository repository = new InMemoryConversationRepository();
        ConversationChatService service = new ConversationChatService(
                repository, new FakeAnswerGenerator(SAMPLE_ANSWER),
                id -> com.chatqy.runtime.EffectiveParams.defaults(), memberLookup());

        long id = service.createConversation(5L, ZHANG_SAN_MEMBER_ID, "   ");

        ConversationRecord conversation = service.getConversation(id);
        assertThat(conversation.userId()).isEqualTo(5L);
        assertThat(conversation.personaMemberId()).isEqualTo(ZHANG_SAN_MEMBER_ID);
        assertThat(conversation.personaSender()).isEqualTo("张三");
        assertThat(conversation.title()).isNull();

        service.ask(id, "  周末去哪喝茶？  ");

        ConversationRecord updated = service.getConversation(id);
        assertThat(updated.title()).isEqualTo("周末去哪喝茶？");
    }

    @Test
    void shouldAllowGenericConversationWithoutPersonaMember() {
        InMemoryConversationRepository repository = new InMemoryConversationRepository();
        ConversationChatService service = new ConversationChatService(
                repository, new FakeAnswerGenerator(SAMPLE_ANSWER),
                id -> com.chatqy.runtime.EffectiveParams.defaults(), memberLookup());

        long id = service.createConversation(5L, null, "通用会话");

        ConversationRecord conversation = service.getConversation(id);
        assertThat(conversation.personaMemberId()).isNull();
        assertThat(conversation.personaSender()).isNull();
        assertThat(conversation.title()).isEqualTo("通用会话");
    }

    @Test
    void shouldPersistUserMessageBeforeAnswerAndAssistantMessageAfterAnswer() {
        InMemoryConversationRepository repository = new InMemoryConversationRepository();
        long conversationId = repository.createConversation(5L, ZHANG_SAN_MEMBER_ID, "张三", null);
        FakeAnswerGenerator generator = new FakeAnswerGenerator(SAMPLE_ANSWER);
        ConversationChatService service = new ConversationChatService(
                repository, generator,
                id -> com.chatqy.runtime.EffectiveParams.defaults(), memberLookup());

        ChatExchange exchange = service.ask(conversationId, " 周末去哪喝茶？ ");

        assertThat(generator.lastPersona).isEqualTo("张三");
        assertThat(generator.lastQuestion).isEqualTo("周末去哪喝茶？");
        assertThat(exchange.conversationId()).isEqualTo(conversationId);
        assertThat(exchange.userMessageId()).isPositive();
        assertThat(exchange.assistantMessageId()).isPositive();
        assertThat(exchange.answer()).isEqualTo(SAMPLE_ANSWER);
        assertThat(repository.touchCalls).isEqualTo(1);

        List<ChatMessageRecord> messages = repository.listMessages(conversationId);
        assertThat(messages).hasSize(2);
        assertThat(messages.get(0).role()).isEqualTo("user");
        assertThat(messages.get(0).content()).isEqualTo("周末去哪喝茶？");
        assertThat(messages.get(0).citations()).isEmpty();
        assertThat(messages.get(0).usage()).isEqualTo(TokenUsage.ZERO);
        assertThat(messages.get(0).model()).isNull();
        assertThat(messages.get(1).role()).isEqualTo("assistant");
        assertThat(messages.get(1).content()).isEqualTo(SAMPLE_ANSWER.answer());
        assertThat(messages.get(1).citations()).isEqualTo(SAMPLE_ANSWER.citations());
        assertThat(messages.get(1).usage()).isEqualTo(SAMPLE_ANSWER.usage());
        assertThat(messages.get(1).model()).isEqualTo("deepseek-chat");
        assertThat(messages.get(1).latencyMs()).isEqualTo(1500);
    }

    @Test
    void shouldPersistAssistantMessageWhenStreamCompletes() {
        InMemoryConversationRepository repository = new InMemoryConversationRepository();
        long conversationId = repository.createConversation(5L, ZHANG_SAN_MEMBER_ID, "张三", "已有标题");
        FakeAnswerGenerator generator = new FakeAnswerGenerator(SAMPLE_ANSWER);
        generator.streamEvents = List.of(
                new ChatStreamEvent.Delta("周末去"),
                new ChatStreamEvent.Delta("人民公园喝茶 [1]。"),
                new ChatStreamEvent.Done(SAMPLE_ANSWER));
        ConversationChatService service = new ConversationChatService(
                repository, generator,
                id -> com.chatqy.runtime.EffectiveParams.defaults(), memberLookup());

        List<ConversationStreamEvent> events = service.stream(conversationId, "周末去哪喝茶？")
                .collectList().block();

        assertThat(events).hasSize(3);
        assertThat(events.get(0)).isEqualTo(new ConversationStreamEvent.Delta("周末去"));
        assertThat(events.get(1)).isEqualTo(new ConversationStreamEvent.Delta("人民公园喝茶 [1]。"));
        ConversationStreamEvent.Done done = (ConversationStreamEvent.Done) events.get(2);
        assertThat(done.exchange().conversationId()).isEqualTo(conversationId);
        assertThat(done.exchange().userMessageId()).isEqualTo(repository.listMessages(conversationId).get(0).id());
        assertThat(done.exchange().assistantMessageId()).isEqualTo(repository.listMessages(conversationId).get(1).id());
        assertThat(done.exchange().answer()).isEqualTo(SAMPLE_ANSWER);
        assertThat(repository.touchCalls).isEqualTo(1);
        assertThat(service.getConversation(conversationId).title()).isEqualTo("已有标题");

        List<ChatMessageRecord> messages = repository.listMessages(conversationId);
        assertThat(messages).hasSize(2);
        assertThat(messages.get(0).role()).isEqualTo("user");
        assertThat(messages.get(1).role()).isEqualTo("assistant");
        assertThat(messages.get(1).citations()).isEqualTo(SAMPLE_ANSWER.citations());
    }

    @Test
    void shouldNotPersistAssistantMessageWhenStreamFails() {
        InMemoryConversationRepository repository = new InMemoryConversationRepository();
        long conversationId = repository.createConversation(5L, ZHANG_SAN_MEMBER_ID, "张三", null);
        FakeAnswerGenerator generator = new FakeAnswerGenerator(SAMPLE_ANSWER);
        generator.streamFailure = new IllegalStateException("模拟流式失败");
        ConversationChatService service = new ConversationChatService(
                repository, generator,
                id -> com.chatqy.runtime.EffectiveParams.defaults(), memberLookup());

        assertThatThrownBy(() -> service.stream(conversationId, "周末去哪喝茶？").collectList().block())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("模拟流式失败");

        List<ChatMessageRecord> messages = repository.listMessages(conversationId);
        assertThat(messages).hasSize(1);
        assertThat(messages.get(0).role()).isEqualTo("user");
        assertThat(repository.touchCalls).isZero();
    }

    @Test
    void shouldValidateArgumentsMemberMappingAndConversationExistence() {
        InMemoryConversationRepository repository = new InMemoryConversationRepository();
        ConversationChatService service = new ConversationChatService(
                repository, new FakeAnswerGenerator(SAMPLE_ANSWER),
                id -> com.chatqy.runtime.EffectiveParams.defaults(), memberLookup());

        assertThatThrownBy(() -> service.createConversation(0L, ZHANG_SAN_MEMBER_ID, "标题"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.createConversation(5L, 0L, "标题"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.createConversation(5L, 99L, "标题"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("群友不存在或尚未映射");
        assertThatThrownBy(() -> service.ask(999L, "问题"))
                .isInstanceOf(ConversationNotFoundException.class)
                .hasMessageContaining("999");
        assertThatThrownBy(() -> service.ask(999L, "  "))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.listMessages(0L))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void shouldPassPersonaAndEffectiveParamsAndEnforceOwnershipAndQuota() {
        InMemoryConversationRepository repository = new InMemoryConversationRepository();
        long conversationId = repository.createConversation(5L, ZHANG_SAN_MEMBER_ID, "张三", null);
        FakeAnswerGenerator generator = new FakeAnswerGenerator(SAMPLE_ANSWER);
        com.chatqy.runtime.EffectiveParams customParams = new com.chatqy.runtime.EffectiveParams(
                12, 0.25, 3, 0.2, 800, 4, 0, 0);
        ConversationChatService service = new ConversationChatService(
                repository, generator, id -> customParams, memberLookup());

        ChatExchange exchange = service.askForUser(conversationId, 5L, "周末去哪喝茶？");
        assertThat(exchange.answer()).isEqualTo(SAMPLE_ANSWER);
        assertThat(generator.lastPersona).isEqualTo("张三");
        assertThat(generator.lastScopes).containsExactly(new SpeakerScope(7L, "张三"));
        assertThat(generator.lastHistory).isEmpty();
        assertThat(generator.lastParams.candidateTopK()).isEqualTo(12);
        assertThat(generator.lastParams.similarityThreshold()).isEqualTo(0.25);
        assertThat(generator.lastParams.rerankTopN()).isEqualTo(3);
        assertThat(generator.lastParams.rerankMinScore()).isEqualTo(0.2);
        assertThat(generator.lastParams.contextMaxTokens()).isEqualTo(800);
        assertThat(generator.lastParams.contextMaxChunks()).isEqualTo(4);

        assertThatThrownBy(() -> service.askForUser(conversationId, 99L, "问题"))
                .isInstanceOf(ConversationNotFoundException.class);
        assertThatThrownBy(() -> service.listMessagesForUser(conversationId, 99L))
                .isInstanceOf(ConversationNotFoundException.class);

        ConversationChatService renamed = new ConversationChatService(
                repository, generator, id -> new com.chatqy.runtime.EffectiveParams(
                12, 0.25, 3, 0.2, 800, 4, 100, 100), memberLookup());
        repository.userTokens.put(5L, 100L);
        assertThatThrownBy(() -> renamed.askForUser(conversationId, 5L, "再来一个问题"))
                .isInstanceOf(TokenQuotaExceededException.class)
                .hasMessageContaining("用户累计 token");
        assertThat(repository.listMessages(conversationId)).hasSize(2);
    }

    @Test
    void shouldPassRecentHistoryBeforeCurrentQuestionAndLimitTurns() {
        InMemoryConversationRepository repository = new InMemoryConversationRepository();
        long conversationId = repository.createConversation(5L, ZHANG_SAN_MEMBER_ID, "张三", null);
        FakeAnswerGenerator generator = new FakeAnswerGenerator(SAMPLE_ANSWER);
        ConversationChatService service = new ConversationChatService(
                repository, generator, id -> com.chatqy.runtime.EffectiveParams.defaults(),
                memberLookup(), new MemoryOptions(1, 1200));

        service.ask(conversationId, "第一问");
        assertThat(generator.lastHistory).isEmpty();

        service.ask(conversationId, "第二问");
        assertThat(generator.lastHistory).hasSize(2);
        assertThat(generator.lastHistory.get(0).role()).isEqualTo("user");
        assertThat(generator.lastHistory.get(0).content()).isEqualTo("第一问");
        assertThat(generator.lastHistory.get(1).role()).isEqualTo("assistant");
        assertThat(generator.lastHistory.get(1).content()).isEqualTo(SAMPLE_ANSWER.answer());
        assertThat(generator.lastHistory).noneMatch(m -> m.content().equals("第二问"));

        service.ask(conversationId, "第三问");
        assertThat(generator.lastHistory).hasSize(2);
        assertThat(generator.lastHistory.get(0).content()).isEqualTo("第二问");
        assertThat(generator.lastHistory.get(1).role()).isEqualTo("assistant");
    }

    @Test
    void shouldRenameAndDeleteOwnedConversation() {
        InMemoryConversationRepository repository = new InMemoryConversationRepository();
        ConversationChatService service = new ConversationChatService(
                repository, new FakeAnswerGenerator(SAMPLE_ANSWER),
                id -> com.chatqy.runtime.EffectiveParams.defaults(), memberLookup());
        long conversationId = service.createConversation(5L, ZHANG_SAN_MEMBER_ID, "旧标题");

        ConversationRecord renamed = service.renameConversation(conversationId, 5L, "  新标题  ");
        assertThat(renamed.title()).isEqualTo("新标题");
        assertThatThrownBy(() -> service.renameConversation(conversationId, 9L, "抢改"))
                .isInstanceOf(ConversationNotFoundException.class);

        service.deleteConversation(conversationId, 5L);
        assertThat(repository.findConversation(conversationId)).isEmpty();
        assertThatThrownBy(() -> service.deleteConversation(conversationId, 5L))
                .isInstanceOf(ConversationNotFoundException.class);
    }

    @Test
    void shouldToggleConversationDebugAndPersistTraceOnlyWhenAllowed() {
        InMemoryConversationRepository repository = new InMemoryConversationRepository();
        long conversationId = repository.createConversation(5L, ZHANG_SAN_MEMBER_ID, "张三", null);
        FakeAnswerGenerator generator = new FakeAnswerGenerator(SAMPLE_ANSWER);
        DebugTrace trace = new DebugTrace(
                new DebugTrace.RequestInfo("问题", "张三", List.of(), 0,
                        10, 0.0, 30, 60, 5, 0.2, 1000, 5),
                new DebugTrace.RetrievalInfo(List.of(), List.of(), false, null,
                        List.of(), List.of(), List.of(), List.of(), null, 3),
                new DebugTrace.PromptInfo("sys", "user", "", 0, 0),
                new DebugTrace.GenerationInfo("deepseek-chat", 10, 5, 15, 100, true));
        generator.debugTraceToReturn = trace;
        ConversationChatService service = new ConversationChatService(
                repository, generator, id -> com.chatqy.runtime.EffectiveParams.defaults(), memberLookup());

        ConversationRecord enabled = service.setDebugEnabled(conversationId, 5L, true);
        assertThat(enabled.debugEnabled()).isTrue();

        // 普通用户请求即使会话开着调试也不能采集链路
        service.askForUser(conversationId, 5L, "普通请求", false);
        assertThat(generator.lastDebug).isFalse();
        assertThat(repository.listMessages(conversationId).get(1).debugTrace()).isNull();
        repository.messages.get(conversationId).clear();
        repository.messageSeq = 0;

        ChatExchange exchange = service.askForUser(conversationId, 5L, "调试请求", true);
        assertThat(generator.lastDebug).isTrue();
        assertThat(exchange.answer().debugTrace()).isEqualTo(trace);
        assertThat(repository.listMessages(conversationId).get(1).debugTrace()).isEqualTo(trace);

        service.ask(conversationId, "内部请求");
        assertThat(generator.lastDebug).isTrue();

        ConversationRecord disabled = service.setDebugEnabled(conversationId, 5L, false);
        assertThat(disabled.debugEnabled()).isFalse();
        service.askForUser(conversationId, 5L, "关闭后请求", true);
        assertThat(generator.lastDebug).isFalse();
    }

    private static class FakeAnswerGenerator implements AnswerGenerator {

        private final ChatAnswer answer;
        String lastQuestion;
        String lastPersona;
        List<SpeakerScope> lastScopes;
        List<ChatHistoryMessage> lastHistory = List.of();
        com.chatqy.generation.GenerationParams lastParams;
        List<ChatStreamEvent> streamEvents = List.of();
        RuntimeException streamFailure;
        DebugTrace debugTraceToReturn;
        boolean lastDebug;

        FakeAnswerGenerator(ChatAnswer answer) {
            this.answer = answer;
        }

        @Override
        public ChatAnswer answer(String question) {
            lastQuestion = question;
            return answer;
        }

        @Override
        public ChatAnswer answer(
                String personaSender,
                String question,
                com.chatqy.generation.GenerationParams params) {
            lastPersona = personaSender;
            lastParams = params;
            return answer(question);
        }

        @Override
        public ChatAnswer answer(
                String personaSender,
                List<SpeakerScope> speakerScopes,
                String question,
                com.chatqy.generation.GenerationParams params) {
            lastScopes = speakerScopes;
            return answer(personaSender, question, params);
        }

        @Override
        public ChatAnswer answer(
                String personaSender,
                List<SpeakerScope> speakerScopes,
                String question,
                com.chatqy.generation.GenerationParams params,
                List<ChatHistoryMessage> history) {
            lastHistory = history == null ? List.of() : List.copyOf(history);
            return answer(personaSender, speakerScopes, question, params);
        }

        @Override
        public ChatAnswer answer(
                String personaSender,
                List<SpeakerScope> speakerScopes,
                String question,
                com.chatqy.generation.GenerationParams params,
                List<ChatHistoryMessage> history,
                boolean debug) {
            lastDebug = debug;
            ChatAnswer base = answer(personaSender, speakerScopes, question, params, history);
            if (debug && debugTraceToReturn != null) {
                return new ChatAnswer(
                        base.answer(), base.citations(), base.usage(),
                        base.model(), base.latencyMs(), base.answered(), debugTraceToReturn);
            }
            return base;
        }

        @Override
        public Flux<ChatStreamEvent> stream(String question) {
            lastQuestion = question;
            if (streamFailure != null) {
                return Flux.error(streamFailure);
            }
            return Flux.fromIterable(streamEvents);
        }

        @Override
        public Flux<ChatStreamEvent> stream(
                String personaSender,
                String question,
                com.chatqy.generation.GenerationParams params) {
            lastPersona = personaSender;
            lastParams = params;
            return stream(question);
        }

        @Override
        public Flux<ChatStreamEvent> stream(
                String personaSender,
                List<SpeakerScope> speakerScopes,
                String question,
                com.chatqy.generation.GenerationParams params) {
            lastScopes = speakerScopes;
            return stream(personaSender, question, params);
        }

        @Override
        public Flux<ChatStreamEvent> stream(
                String personaSender,
                List<SpeakerScope> speakerScopes,
                String question,
                com.chatqy.generation.GenerationParams params,
                List<ChatHistoryMessage> history) {
            lastHistory = history == null ? List.of() : List.copyOf(history);
            return stream(personaSender, speakerScopes, question, params);
        }
    }

    private static class InMemoryConversationRepository implements ConversationRepository {

        private final Map<Long, ConversationRecord> conversations = new LinkedHashMap<>();
        private final Map<Long, List<ChatMessageRecord>> messages = new LinkedHashMap<>();
        private final Map<Long, Long> userTokens = new LinkedHashMap<>();
        private long conversationSeq;
        private long messageSeq;
        int touchCalls;

        @Override
        public long createConversation(long userId, Long personaMemberId, String personaSender, String title) {
            long id = ++conversationSeq;
            LocalDateTime now = LocalDateTime.now();
            conversations.put(id, new ConversationRecord(
                    id, userId, personaMemberId, personaSender, title, now, now));
            messages.put(id, new ArrayList<>());
            return id;
        }

        @Override
        public Optional<ConversationRecord> findConversation(long conversationId) {
            return Optional.ofNullable(conversations.get(conversationId));
        }

        @Override
        public List<ConversationRecord> listConversationsByUser(long userId) {
            return conversations.values().stream()
                    .filter(c -> c.userId() == userId)
                    .toList();
        }

        @Override
        public void touchConversation(long conversationId) {
            touchCalls++;
            ConversationRecord current = conversations.get(conversationId);
            if (current != null) {
                conversations.put(conversationId, new ConversationRecord(
                        current.id(), current.userId(), current.personaMemberId(), current.personaSender(),
                        current.title(), current.createdAt(), LocalDateTime.now(), current.debugEnabled()));
            }
        }

        @Override
        public void setTitleIfBlank(long conversationId, String title) {
            ConversationRecord current = conversations.get(conversationId);
            if (current != null && (current.title() == null || current.title().isBlank())) {
                conversations.put(conversationId, new ConversationRecord(
                        current.id(), current.userId(), current.personaMemberId(), current.personaSender(),
                        title, current.createdAt(), current.updatedAt(), current.debugEnabled()));
            }
        }

        @Override
        public void updateTitle(long conversationId, String title) {
            ConversationRecord current = conversations.get(conversationId);
            if (current != null) {
                conversations.put(conversationId, new ConversationRecord(
                        current.id(), current.userId(), current.personaMemberId(), current.personaSender(),
                        title, current.createdAt(), LocalDateTime.now(), current.debugEnabled()));
            }
        }

        @Override
        public void updateDebugEnabled(long conversationId, boolean enabled) {
            ConversationRecord current = conversations.get(conversationId);
            if (current != null) {
                conversations.put(conversationId, new ConversationRecord(
                        current.id(), current.userId(), current.personaMemberId(), current.personaSender(),
                        current.title(), current.createdAt(), current.updatedAt(), enabled));
            }
        }

        @Override
        public void deleteConversation(long conversationId) {
            conversations.remove(conversationId);
            messages.remove(conversationId);
        }

        @Override
        public long sumTokensByUser(long userId) {
            return userTokens.getOrDefault(userId, 0L);
        }

        @Override
        public long insertUserMessage(long conversationId, String content) {
            long id = ++messageSeq;
            messages.get(conversationId).add(new ChatMessageRecord(
                    id, conversationId, "user", content, List.of(), TokenUsage.ZERO,
                    null, null, LocalDateTime.now()));
            return id;
        }

        @Override
        public long insertAssistantMessage(
                long conversationId, String content, List<Citation> citations,
                TokenUsage usage, String model, long latencyMs) {
            return insertAssistantMessage(
                    conversationId, content, citations, usage, model, latencyMs, null);
        }

        @Override
        public long insertAssistantMessage(
                long conversationId, String content, List<Citation> citations,
                TokenUsage usage, String model, long latencyMs, DebugTrace debugTrace) {
            long id = ++messageSeq;
            messages.get(conversationId).add(new ChatMessageRecord(
                    id, conversationId, "assistant", content, citations, usage,
                    model, (int) latencyMs, LocalDateTime.now(), debugTrace));
            return id;
        }

        @Override
        public List<ChatMessageRecord> listMessages(long conversationId) {
            return List.copyOf(messages.getOrDefault(conversationId, List.of()));
        }
    }
}