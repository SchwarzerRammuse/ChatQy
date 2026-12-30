package com.chatqy.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import com.chatqy.auth.CurrentUser;
import com.chatqy.conversation.ChatMessageRecord;
import com.chatqy.conversation.ConversationChatService;
import com.chatqy.conversation.ConversationRecord;
import com.chatqy.conversation.ConversationRepository;
import com.chatqy.generation.AnswerGenerator;
import com.chatqy.generation.ChatAnswer;
import com.chatqy.generation.ChatStreamEvent;
import com.chatqy.generation.Citation;
import com.chatqy.generation.TokenUsage;
import com.chatqy.member.GroupMember;
import com.chatqy.member.MemberLookup;
import com.chatqy.runtime.EffectiveParams;

import reactor.core.publisher.Flux;
import tools.jackson.databind.json.JsonMapper;

class ConversationControllerTest {

    private static final CurrentUser USER = new CurrentUser(5L, "tester", "normal");
    private static final CurrentUser ADMIN = new CurrentUser(7L, "boss", "admin");
    private static final CurrentUser OTHER_USER = new CurrentUser(6L, "other", "normal");
    private static final long ZHANG_SAN_MEMBER_ID = 11L;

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

    private InMemoryConversationRepository repository;
    private FakeAnswerGenerator generator;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        repository = new InMemoryConversationRepository();
        generator = new FakeAnswerGenerator(SAMPLE_ANSWER);
        LocalDateTime now = LocalDateTime.of(2025, 1, 1, 0, 0);
        MemberLookup lookup = id -> id == ZHANG_SAN_MEMBER_ID
                ? Optional.of(new GroupMember(ZHANG_SAN_MEMBER_ID, "张三", now, now))
                : Optional.empty();
        ConversationChatService service = new ConversationChatService(
                repository, generator, id -> EffectiveParams.defaults(), lookup);
        ConversationController controller = new ConversationController(service, JsonMapper.shared());
        mockMvc = MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new ApiExceptionHandler())
                .build();
    }

    private static MockHttpServletRequestBuilder asUser(MockHttpServletRequestBuilder builder, CurrentUser user) {
        return builder.requestAttr(CurrentUser.REQUEST_ATTRIBUTE, user);
    }

    @Test
    void shouldCreateListAndGetConversationWithMappedMember() throws Exception {
        mockMvc.perform(asUser(post("/api/conversations")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"personaMemberId\":11}"), USER))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(1))
                .andExpect(jsonPath("$.userId").value(5))
                .andExpect(jsonPath("$.personaMemberId").value(11))
                .andExpect(jsonPath("$.personaSender").value("张三"));

        mockMvc.perform(asUser(get("/api/conversations"), USER))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(1))
                .andExpect(jsonPath("$[0].personaMemberId").value(11));

        mockMvc.perform(asUser(get("/api/conversations/1"), USER))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.personaSender").value("张三"));
    }

    @Test
    void shouldAllowCreatingGenericConversationWithoutPersona() throws Exception {
        mockMvc.perform(asUser(post("/api/conversations")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"全库问答\"}"), USER))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.personaMemberId").doesNotExist())
                .andExpect(jsonPath("$.personaSender").doesNotExist())
                .andExpect(jsonPath("$.title").value("全库问答"));
    }

    @Test
    void shouldHideOtherUsersConversationAndAllowRenameDelete() throws Exception {
        long conversationId = repository.createConversation(5L, ZHANG_SAN_MEMBER_ID, "张三", "旧标题");

        mockMvc.perform(asUser(get("/api/conversations/{id}", conversationId), OTHER_USER))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("CONVERSATION_NOT_FOUND"));
        mockMvc.perform(asUser(get("/api/conversations/{id}/messages", conversationId), OTHER_USER))
                .andExpect(status().isNotFound());
        mockMvc.perform(asUser(post("/api/conversations/{id}/messages", conversationId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"question\":\"问题\"}"), OTHER_USER))
                .andExpect(status().isNotFound());
        mockMvc.perform(asUser(get("/api/conversations"), OTHER_USER))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").isEmpty());

        mockMvc.perform(asUser(patch("/api/conversations/{id}", conversationId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"新标题\"}"), USER))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.title").value("新标题"));

        mockMvc.perform(asUser(delete("/api/conversations/{id}", conversationId), USER))
                .andExpect(status().isNoContent());
        assertThat(repository.findConversation(conversationId)).isEmpty();
    }

    @Test
    void shouldAnswerSynchronouslyAndReturnMessages() throws Exception {
        long conversationId = repository.createConversation(7L, ZHANG_SAN_MEMBER_ID, "张三", null);

        mockMvc.perform(asUser(post("/api/conversations/{id}/messages", conversationId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"question\":\"周末去哪喝茶？\"}"), ADMIN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.conversationId").value(conversationId))
                .andExpect(jsonPath("$.userMessageId").value(1))
                .andExpect(jsonPath("$.assistantMessageId").value(2))
                .andExpect(jsonPath("$.answer.answered").value(true))
                .andExpect(jsonPath("$.answer.answer").value("周末去人民公园喝茶 [1]。"))
                .andExpect(jsonPath("$.answer.usage.totalTokens").value(145))
                .andExpect(jsonPath("$.answer.citations[0].chunkId").value(101));

        mockMvc.perform(asUser(get("/api/conversations/{id}/messages", conversationId), ADMIN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].role").value("user"))
                .andExpect(jsonPath("$[0].content").value("周末去哪喝茶？"))
                .andExpect(jsonPath("$[1].role").value("assistant"))
                .andExpect(jsonPath("$[1].content").value("周末去人民公园喝茶 [1]。"))
                .andExpect(jsonPath("$[1].citations[0].chunkId").value(101))
                .andExpect(jsonPath("$[1].usage.totalTokens").value(145))
                .andExpect(jsonPath("$[1].model").value("deepseek-chat"))
                .andExpect(jsonPath("$[1].latencyMs").value(1500));
    }

    @Test
    void shouldHideCitationsAndMarkersForNormalUserInAnswerHistoryAndStream() throws Exception {
        long conversationId = repository.createConversation(5L, ZHANG_SAN_MEMBER_ID, "张三", null);

        mockMvc.perform(asUser(post("/api/conversations/{id}/messages", conversationId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"question\":\"周末去哪喝茶？\"}"), USER))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.answer.answer").value("周末去人民公园喝茶。"))
                .andExpect(jsonPath("$.answer.citations").isEmpty());

        mockMvc.perform(asUser(get("/api/conversations/{id}/messages", conversationId), USER))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[1].role").value("assistant"))
                .andExpect(jsonPath("$[1].content").value("周末去人民公园喝茶。"))
                .andExpect(jsonPath("$[1].citations").isEmpty());

        repository.messages.get(conversationId).clear();
        repository.messageSeq = 0;
        generator.streamEvents = List.of(
                new ChatStreamEvent.Delta("周末去["),
                new ChatStreamEvent.Delta("1]喝茶 [2"),
                new ChatStreamEvent.Delta("]。"),
                new ChatStreamEvent.Done(SAMPLE_ANSWER));

        MvcResult result = mockMvc.perform(asUser(post("/api/conversations/{id}/messages/stream", conversationId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .accept(MediaType.TEXT_EVENT_STREAM)
                        .content("{\"question\":\"周末去哪喝茶？\"}"), USER))
                .andExpect(request().asyncStarted())
                .andReturn();
        mockMvc.perform(asyncDispatch(result)).andExpect(status().isOk());

        String body = result.getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(body)
                .contains("event:delta")
                .contains("{\"text\":\"周末去\"}")
                .contains("{\"text\":\"喝茶\"}")
                .doesNotContain("[1]")
                .doesNotContain("[2]")
                .doesNotContain("chunkId")
                .doesNotContain("corpusId")
                .contains("\"citations\":[]")
                .contains("\"answer\":\"周末去人民公园喝茶。\"");

        // 数据库仍保留完整引用与带标记的原文，供管理员分析使用
        assertThat(repository.listMessages(conversationId).get(1).citations()).hasSize(1);
        assertThat(repository.listMessages(conversationId).get(1).content()).isEqualTo("周末去人民公园喝茶 [1]。");
    }

    @Test
    void shouldStreamDeltaDoneAndPersistMessages() throws Exception {
        generator.streamEvents = List.of(
                new ChatStreamEvent.Delta("周末去"),
                new ChatStreamEvent.Delta("人民公园喝茶 [1]。"),
                new ChatStreamEvent.Done(SAMPLE_ANSWER));
        long conversationId = repository.createConversation(7L, ZHANG_SAN_MEMBER_ID, "张三", null);

        MvcResult result = mockMvc.perform(asUser(post("/api/conversations/{id}/messages/stream", conversationId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .accept(MediaType.TEXT_EVENT_STREAM)
                        .content("{\"question\":\"周末去哪喝茶？\"}"), ADMIN))
                .andExpect(request().asyncStarted())
                .andReturn();

        mockMvc.perform(asyncDispatch(result))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_EVENT_STREAM));

        String body = result.getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(body)
                .contains("event:delta")
                .contains("{\"text\":\"周末去\"}")
                .contains("{\"text\":\"人民公园喝茶 [1]。\"}")
                .contains("event:done")
                .contains("\"assistantMessageId\":2")
                .contains("\"answer\":\"周末去人民公园喝茶 [1]。\"")
                .contains("\"chunkId\":101");
        assertThat(repository.listMessages(conversationId)).hasSize(2);
    }

    @Test
    void shouldEmitSseErrorEventWhenStreamFails() throws Exception {
        generator.streamFailure = new IllegalStateException("模拟流式失败");
        long conversationId = repository.createConversation(5L, ZHANG_SAN_MEMBER_ID, "张三", null);

        MvcResult result = mockMvc.perform(asUser(post("/api/conversations/{id}/messages/stream", conversationId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .accept(MediaType.TEXT_EVENT_STREAM)
                        .content("{\"question\":\"周末去哪喝茶？\"}"), USER))
                .andExpect(request().asyncStarted())
                .andReturn();

        mockMvc.perform(asyncDispatch(result))
                .andExpect(status().isOk());

        String body = result.getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(body)
                .contains("event:error")
                .contains("\"code\":\"STREAM_ERROR\"")
                .contains("模拟流式失败");
        assertThat(repository.listMessages(conversationId)).hasSize(1);
    }

    @Test
    void shouldReturnValidationAndNotFoundErrors() throws Exception {
        mockMvc.perform(asUser(post("/api/conversations")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"personaMemberId\":0}"), USER))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

        mockMvc.perform(asUser(post("/api/conversations")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"personaMemberId\":99}"), USER))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("BAD_REQUEST"));

        long conversationId = repository.createConversation(5L, ZHANG_SAN_MEMBER_ID, "张三", null);
        mockMvc.perform(asUser(post("/api/conversations/{id}/messages", conversationId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"question\":\"   \"}"), USER))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

        mockMvc.perform(asUser(post("/api/conversations/999/messages")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"question\":\"问题\"}"), USER))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("CONVERSATION_NOT_FOUND"));

        mockMvc.perform(asUser(post("/api/conversations/999/messages/stream")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"question\":\"问题\"}"), USER))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("CONVERSATION_NOT_FOUND"));

        mockMvc.perform(asUser(get("/api/conversations/999/messages"), USER))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("CONVERSATION_NOT_FOUND"));
    }

    private static class FakeAnswerGenerator implements AnswerGenerator {

        private final ChatAnswer answer;
        List<ChatStreamEvent> streamEvents = List.of();
        RuntimeException streamFailure;

        FakeAnswerGenerator(ChatAnswer answer) {
            this.answer = answer;
        }

        @Override
        public ChatAnswer answer(String question) {
            return answer;
        }

        @Override
        public Flux<ChatStreamEvent> stream(String question) {
            if (streamFailure != null) {
                return Flux.error(streamFailure);
            }
            return Flux.fromIterable(streamEvents);
        }
    }

    private static class InMemoryConversationRepository implements ConversationRepository {

        private final Map<Long, ConversationRecord> conversations = new LinkedHashMap<>();
        private final Map<Long, List<ChatMessageRecord>> messages = new LinkedHashMap<>();
        private long conversationSeq;
        private long messageSeq;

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
            var current = conversations.get(conversationId);
            if (current != null) {
                conversations.put(conversationId, new ConversationRecord(
                        current.id(), current.userId(), current.personaMemberId(), current.personaSender(),
                        current.title(), current.createdAt(), LocalDateTime.now()));
            }
        }

        @Override
        public void setTitleIfBlank(long conversationId, String title) {
            var current = conversations.get(conversationId);
            if (current != null && (current.title() == null || current.title().isBlank())) {
                conversations.put(conversationId, new ConversationRecord(
                        current.id(), current.userId(), current.personaMemberId(), current.personaSender(),
                        title, current.createdAt(), current.updatedAt()));
            }
        }

        @Override
        public void updateTitle(long conversationId, String title) {
            var current = conversations.get(conversationId);
            if (current != null) {
                conversations.put(conversationId, new ConversationRecord(
                        current.id(), current.userId(), current.personaMemberId(), current.personaSender(),
                        title, current.createdAt(), LocalDateTime.now()));
            }
        }

        @Override
        public void deleteConversation(long conversationId) {
            conversations.remove(conversationId);
            messages.remove(conversationId);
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