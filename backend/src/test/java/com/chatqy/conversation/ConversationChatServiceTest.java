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

import com.chatqy.generation.AnswerGenerator;
import com.chatqy.generation.ChatAnswer;
import com.chatqy.generation.ChatStreamEvent;
import com.chatqy.generation.Citation;
import com.chatqy.generation.TokenUsage;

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

    @Test
    void shouldCreateConversationAndUseFirstQuestionAsTitle() {
        InMemoryConversationRepository repository = new InMemoryConversationRepository();
        ConversationChatService service = new ConversationChatService(repository, new FakeAnswerGenerator(SAMPLE_ANSWER));

        long id = service.createConversation(5L, 7L, "张三", "   ");

        ConversationRecord conversation = service.getConversation(id);
        assertThat(conversation.userId()).isEqualTo(5L);
        assertThat(conversation.corpusId()).isEqualTo(7L);
        assertThat(conversation.personaSender()).isEqualTo("张三");
        assertThat(conversation.title()).isNull();

        service.ask(id, "  周末去哪喝茶？  ");

        ConversationRecord updated = service.getConversation(id);
        assertThat(updated.title()).isEqualTo("周末去哪喝茶？");
    }

    @Test
    void shouldPersistUserMessageBeforeAnswerAndAssistantMessageAfterAnswer() {
        InMemoryConversationRepository repository = new InMemoryConversationRepository();
        long conversationId = repository.createConversation(5L, 7L, "张三", null);
        FakeAnswerGenerator generator = new FakeAnswerGenerator(SAMPLE_ANSWER);
        ConversationChatService service = new ConversationChatService(repository, generator);

        ChatExchange exchange = service.ask(conversationId, " 周末去哪喝茶？ ");

        assertThat(generator.lastCorpusId).isEqualTo(7L);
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
        long conversationId = repository.createConversation(5L, 7L, "张三", "已有标题");
        FakeAnswerGenerator generator = new FakeAnswerGenerator(SAMPLE_ANSWER);
        generator.streamEvents = List.of(
                new ChatStreamEvent.Delta("周末去"),
                new ChatStreamEvent.Delta("人民公园喝茶 [1]。"),
                new ChatStreamEvent.Done(SAMPLE_ANSWER));
        ConversationChatService service = new ConversationChatService(repository, generator);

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
        long conversationId = repository.createConversation(5L, 7L, "张三", null);
        FakeAnswerGenerator generator = new FakeAnswerGenerator(SAMPLE_ANSWER);
        generator.streamFailure = new IllegalStateException("模拟流式失败");
        ConversationChatService service = new ConversationChatService(repository, generator);

        assertThatThrownBy(() -> service.stream(conversationId, "周末去哪喝茶？").collectList().block())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("模拟流式失败");

        List<ChatMessageRecord> messages = repository.listMessages(conversationId);
        assertThat(messages).hasSize(1);
        assertThat(messages.get(0).role()).isEqualTo("user");
        assertThat(repository.touchCalls).isZero();
    }

    @Test
    void shouldValidateArgumentsAndConversationExistence() {
        InMemoryConversationRepository repository = new InMemoryConversationRepository();
        ConversationChatService service = new ConversationChatService(repository, new FakeAnswerGenerator(SAMPLE_ANSWER));

        assertThatThrownBy(() -> service.createConversation(0L, 7L, "张三", "标题"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.createConversation(5L, 0L, "张三", "标题"))
                .isInstanceOf(IllegalArgumentException.class);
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
        long conversationId = repository.createConversation(5L, 7L, "张三", null);
        FakeAnswerGenerator generator = new FakeAnswerGenerator(SAMPLE_ANSWER);
        com.chatqy.runtime.EffectiveParams customParams = new com.chatqy.runtime.EffectiveParams(
                12, 0.25, 3, 800, 4, 0, 0);
        ConversationChatService service = new ConversationChatService(
                repository, generator, id -> customParams);

        ChatExchange exchange = service.askForUser(conversationId, 5L, "周末去哪喝茶？");
        assertThat(exchange.answer()).isEqualTo(SAMPLE_ANSWER);
        assertThat(generator.lastPersona).isEqualTo("张三");
        assertThat(generator.lastParams.candidateTopK()).isEqualTo(12);
        assertThat(generator.lastParams.similarityThreshold()).isEqualTo(0.25);
        assertThat(generator.lastParams.rerankTopN()).isEqualTo(3);
        assertThat(generator.lastParams.contextMaxTokens()).isEqualTo(800);
        assertThat(generator.lastParams.contextMaxChunks()).isEqualTo(4);

        assertThatThrownBy(() -> service.askForUser(conversationId, 99L, "问题"))
                .isInstanceOf(ConversationNotFoundException.class);
        assertThatThrownBy(() -> service.listMessagesForUser(conversationId, 99L))
                .isInstanceOf(ConversationNotFoundException.class);

        ConversationChatService renamed = new ConversationChatService(
                repository, generator, id -> new com.chatqy.runtime.EffectiveParams(
                12, 0.25, 3, 800, 4, 100, 100));
        repository.userTokens.put(5L, 100L);
        assertThatThrownBy(() -> renamed.askForUser(conversationId, 5L, "再来一个问题"))
                .isInstanceOf(TokenQuotaExceededException.class)
                .hasMessageContaining("用户累计 token");
        assertThat(repository.listMessages(conversationId)).hasSize(2);
    }

    @Test
    void shouldRenameAndDeleteOwnedConversation() {
        InMemoryConversationRepository repository = new InMemoryConversationRepository();
        ConversationChatService service = new ConversationChatService(repository, new FakeAnswerGenerator(SAMPLE_ANSWER));
        long conversationId = service.createConversation(5L, 7L, "张三", "旧标题");

        ConversationRecord renamed = service.renameConversation(conversationId, 5L, "  新标题  ");
        assertThat(renamed.title()).isEqualTo("新标题");
        assertThatThrownBy(() -> service.renameConversation(conversationId, 9L, "抢改"))
                .isInstanceOf(ConversationNotFoundException.class);

        service.deleteConversation(conversationId, 5L);
        assertThat(repository.findConversation(conversationId)).isEmpty();
        assertThatThrownBy(() -> service.deleteConversation(conversationId, 5L))
                .isInstanceOf(ConversationNotFoundException.class);
    }

    private static class FakeAnswerGenerator implements AnswerGenerator {

        private final ChatAnswer answer;
        long lastCorpusId;
        String lastQuestion;
        String lastPersona;
        com.chatqy.generation.GenerationParams lastParams;
        List<ChatStreamEvent> streamEvents = List.of();
        RuntimeException streamFailure;

        FakeAnswerGenerator(ChatAnswer answer) {
            this.answer = answer;
        }

        @Override
        public ChatAnswer answer(long corpusId, String question) {
            lastCorpusId = corpusId;
            lastQuestion = question;
            return answer;
        }

        @Override
        public ChatAnswer answer(
                long corpusId,
                String personaSender,
                String question,
                com.chatqy.generation.GenerationParams params) {
            lastPersona = personaSender;
            lastParams = params;
            return answer(corpusId, question);
        }

        @Override
        public Flux<ChatStreamEvent> stream(long corpusId, String question) {
            lastCorpusId = corpusId;
            lastQuestion = question;
            if (streamFailure != null) {
                return Flux.error(streamFailure);
            }
            return Flux.fromIterable(streamEvents);
        }

        @Override
        public Flux<ChatStreamEvent> stream(
                long corpusId,
                String personaSender,
                String question,
                com.chatqy.generation.GenerationParams params) {
            lastPersona = personaSender;
            lastParams = params;
            return stream(corpusId, question);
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
        public long createConversation(long userId, long corpusId, String personaSender, String title) {
            long id = ++conversationSeq;
            LocalDateTime now = LocalDateTime.now();
            conversations.put(id, new ConversationRecord(
                    id, userId, corpusId, personaSender, title, now, now));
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
                        current.id(), current.userId(), current.corpusId(), current.personaSender(),
                        current.title(), current.createdAt(), LocalDateTime.now()));
            }
        }

        @Override
        public void setTitleIfBlank(long conversationId, String title) {
            ConversationRecord current = conversations.get(conversationId);
            if (current != null && (current.title() == null || current.title().isBlank())) {
                conversations.put(conversationId, new ConversationRecord(
                        current.id(), current.userId(), current.corpusId(), current.personaSender(),
                        title, current.createdAt(), current.updatedAt()));
            }
        }

        @Override
        public void updateTitle(long conversationId, String title) {
            ConversationRecord current = conversations.get(conversationId);
            if (current != null) {
                conversations.put(conversationId, new ConversationRecord(
                        current.id(), current.userId(), current.corpusId(), current.personaSender(),
                        title, current.createdAt(), LocalDateTime.now()));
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
            long id = ++messageSeq;
            messages.get(conversationId).add(new ChatMessageRecord(
                    id, conversationId, "assistant", content, citations, usage,
                    model, (int) latencyMs, LocalDateTime.now()));
            return id;
        }

        @Override
        public List<ChatMessageRecord> listMessages(long conversationId) {
            return List.copyOf(messages.getOrDefault(conversationId, List.of()));
        }
    }
}