package com.chatqy.generation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.metadata.ChatResponseMetadata;
import org.springframework.ai.chat.metadata.DefaultUsage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.filter.Filter;

import com.chatqy.importer.chunk.TokenCounter;
import com.chatqy.retrieval.ChunkRetrievalService;
import com.chatqy.retrieval.ChunkSearchService;
import com.chatqy.retrieval.RetrievalOptions;
import com.chatqy.rerank.RerankClient;
import com.chatqy.rerank.RerankItem;
import com.chatqy.rerank.RerankOptions;

import reactor.core.publisher.Flux;

class ChatGenerationServiceTest {

    private static final ZoneId CHAT_ZONE = ZoneId.of("Asia/Shanghai");

    @Test
    void shouldGenerateAnswerWithCitationsAndTokenUsage() {
        FakeVectorStore vectorStore = new FakeVectorStore();
        vectorStore.documents = List.of(Document.builder()
                .id("id-101")
                .text("张三：周末大家去人民公园喝茶吧，下午三点在湖边集合。")
                .metadata(metadata())
                .score(0.72)
                .build());
        FakeRerankClient rerankClient = new FakeRerankClient(List.of(new RerankItem(0, 0.95)));
        ChunkSearchService searchService = searchService(vectorStore, rerankClient);

        FakeChatModel chatModel = new FakeChatModel();
        chatModel.response = response("周末去人民公园喝茶吧，下午三点在湖边集合 [1]。", 120, 25, 145);
        ChatGenerationService service = generationService(searchService, chatModel);

        ChatAnswer answer = service.answer(7L, "周末去哪喝茶？");

        assertThat(answer.answered()).isTrue();
        assertThat(answer.answer()).isEqualTo("周末去人民公园喝茶吧，下午三点在湖边集合 [1]。");
        assertThat(answer.model()).isEqualTo("deepseek-chat");
        assertThat(answer.usage()).isEqualTo(new TokenUsage(120, 25, 145));
        assertThat(answer.citations()).hasSize(1);
        Citation citation = answer.citations().get(0);
        assertThat(citation.index()).isEqualTo(1);
        assertThat(citation.chunkId()).isEqualTo(101L);
        assertThat(citation.speakers()).containsExactly("张三", "李四");
        assertThat(citation.rerankScore()).isEqualTo(0.95);

        assertThat(chatModel.lastPrompt).isNotNull();
        assertThat(chatModel.lastPrompt.getSystemMessage().getText())
                .contains("ChatQy")
                .contains("引用编号");
        String userText = chatModel.lastPrompt.getUserMessage().getText();
        assertThat(userText)
                .contains("【参考资料】")
                .contains("[1] 2025-05-01 15:00~2025-05-01 15:05 | 发言人：张三、李四")
                .contains("张三：周末大家去人民公园喝茶吧")
                .contains("【问题】")
                .contains("周末去哪喝茶？");
    }

    @Test
    void shouldReturnNoAnswerFallbackWithoutCallingChatModelWhenNoContext() {
        FakeVectorStore vectorStore = new FakeVectorStore();
        vectorStore.documents = List.of();
        FakeRerankClient rerankClient = new FakeRerankClient(List.of());
        ChunkSearchService searchService = searchService(vectorStore, rerankClient);

        FakeChatModel chatModel = new FakeChatModel();
        ChatGenerationService service = generationService(searchService, chatModel);

        ChatAnswer answer = service.answer(7L, "一个查不到的问题");

        assertThat(answer.answered()).isFalse();
        assertThat(answer.answer()).isEqualTo(ChatGenerationService.NO_ANSWER_TEXT);
        assertThat(answer.citations()).isEmpty();
        assertThat(answer.usage()).isEqualTo(TokenUsage.ZERO);
        assertThat(answer.model()).isEqualTo("none");
        assertThat(chatModel.calls).isZero();
        assertThat(rerankClient.calls).isZero();
    }

    @Test
    void shouldWrapChatModelFailureAndEmptyAnswer() {
        FakeVectorStore vectorStore = new FakeVectorStore();
        vectorStore.documents = List.of(singleDocument());
        ChunkSearchService searchService = searchService(vectorStore, new FakeRerankClient(List.of(new RerankItem(0, 0.9))));

        FakeChatModel failingModel = new FakeChatModel();
        failingModel.failure = new IllegalStateException("模拟 DeepSeek 失败");
        ChatGenerationService failingService = generationService(searchService, failingModel);
        assertThatThrownBy(() -> failingService.answer(7L, "周末去哪喝茶？"))
                .isInstanceOf(ChatGenerationException.class)
                .hasMessageContaining("corpusId=7")
                .hasCauseInstanceOf(IllegalStateException.class);

        FakeChatModel emptyModel = new FakeChatModel();
        emptyModel.response = response("   ", 10, 0, 10);
        ChatGenerationService emptyService = generationService(searchService, emptyModel);
        assertThatThrownBy(() -> emptyService.answer(7L, "周末去哪喝茶？"))
                .isInstanceOf(ChatGenerationException.class)
                .hasMessageContaining("空回答");

        ChatGenerationService service = generationService(searchService, new FakeChatModel());
        assertThatThrownBy(() -> service.answer(0L, "问题"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.answer(7L, "  "))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void shouldStreamDeltasThenDoneWithUsageAndCitations() {
        FakeVectorStore vectorStore = new FakeVectorStore();
        vectorStore.documents = List.of(singleDocument());
        ChunkSearchService searchService = searchService(
                vectorStore, new FakeRerankClient(List.of(new RerankItem(0, 0.9))));
        FakeChatModel chatModel = new FakeChatModel();
        chatModel.streamChunks = List.of(
                streamResponse("周末去", 0, 0, 0),
                streamResponse("人民公园喝茶 [1]。", 120, 25, 145));
        ChatGenerationService service = generationService(searchService, chatModel);

        List<ChatStreamEvent> events = service.stream(7L, "周末去哪喝茶？").collectList().block();

        assertThat(events).hasSize(3);
        assertThat(events.get(0)).isEqualTo(new ChatStreamEvent.Delta("周末去"));
        assertThat(events.get(1)).isEqualTo(new ChatStreamEvent.Delta("人民公园喝茶 [1]。"));
        ChatStreamEvent.Done done = (ChatStreamEvent.Done) events.get(2);
        ChatAnswer answer = done.answer();
        assertThat(answer.answered()).isTrue();
        assertThat(answer.answer()).isEqualTo("周末去人民公园喝茶 [1]。");
        assertThat(answer.model()).isEqualTo("deepseek-chat");
        assertThat(answer.usage()).isEqualTo(new TokenUsage(120, 25, 145));
        assertThat(answer.citations()).hasSize(1);
        assertThat(answer.citations().get(0).chunkId()).isEqualTo(101L);

        assertThat(chatModel.streamCalls).isEqualTo(1);
        assertThat(chatModel.streamPrompt.getUserMessage().getText())
                .contains("【参考资料】")
                .contains("张三：周末大家去人民公园喝茶吧。");
    }

    @Test
    void shouldStreamFallbackWithoutCallingChatModelWhenNoContext() {
        FakeVectorStore vectorStore = new FakeVectorStore();
        vectorStore.documents = List.of();
        ChunkSearchService searchService = searchService(vectorStore, new FakeRerankClient(List.of()));
        FakeChatModel chatModel = new FakeChatModel();
        ChatGenerationService service = generationService(searchService, chatModel);

        List<ChatStreamEvent> events = service.stream(7L, "一个查不到的问题").collectList().block();

        assertThat(events).hasSize(2);
        assertThat(events.get(0)).isEqualTo(new ChatStreamEvent.Delta(ChatGenerationService.NO_ANSWER_TEXT));
        ChatAnswer answer = ((ChatStreamEvent.Done) events.get(1)).answer();
        assertThat(answer.answered()).isFalse();
        assertThat(answer.model()).isEqualTo("none");
        assertThat(answer.usage()).isEqualTo(TokenUsage.ZERO);
        assertThat(chatModel.streamCalls).isZero();
    }

    @Test
    void shouldEstimateUsageWhenStreamingChunksHaveNoUsage() {
        FakeVectorStore vectorStore = new FakeVectorStore();
        vectorStore.documents = List.of(singleDocument());
        ChunkSearchService searchService = searchService(
                vectorStore, new FakeRerankClient(List.of(new RerankItem(0, 0.9))));
        FakeChatModel chatModel = new FakeChatModel();
        chatModel.streamChunks = List.of(streamResponse("没有 usage 的回答", 0, 0, 0));
        ChatGenerationService service = generationService(searchService, chatModel);

        List<ChatStreamEvent> events = service.stream(7L, "周末去哪喝茶？").collectList().block();

        ChatAnswer answer = ((ChatStreamEvent.Done) events.get(events.size() - 1)).answer();
        assertThat(answer.answer()).isEqualTo("没有 usage 的回答");
        assertThat(answer.usage().promptTokens()).isPositive();
        assertThat(answer.usage().completionTokens()).isEqualTo("没有 usage 的回答".length());
        assertThat(answer.usage().totalTokens())
                .isEqualTo(answer.usage().promptTokens() + answer.usage().completionTokens());
    }

    @Test
    void shouldWrapStreamingFailureAndRejectEmptyStream() {
        FakeVectorStore vectorStore = new FakeVectorStore();
        vectorStore.documents = List.of(singleDocument());
        ChunkSearchService searchService = searchService(
                vectorStore, new FakeRerankClient(List.of(new RerankItem(0, 0.9))));

        FakeChatModel failingModel = new FakeChatModel();
        failingModel.streamFailure = new IllegalStateException("模拟流式 DeepSeek 失败");
        ChatGenerationService failingService = generationService(searchService, failingModel);
        assertThatThrownBy(() -> failingService.stream(7L, "周末去哪喝茶？").collectList().block())
                .isInstanceOf(ChatGenerationException.class)
                .hasMessageContaining("流式大模型调用失败")
                .hasCauseInstanceOf(IllegalStateException.class);

        FakeChatModel emptyModel = new FakeChatModel();
        emptyModel.streamChunks = List.of(streamResponse("   ", 0, 0, 0));
        ChatGenerationService emptyService = generationService(searchService, emptyModel);
        assertThatThrownBy(() -> emptyService.stream(7L, "周末去哪喝茶？").collectList().block())
                .isInstanceOf(ChatGenerationException.class)
                .hasMessageContaining("空回答");

        ChatGenerationService service = generationService(searchService, new FakeChatModel());
        assertThatThrownBy(() -> service.stream(0L, "问题"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.stream(7L, "  "))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void shouldUsePersonaAndCustomGenerationParams() {
        FakeVectorStore vectorStore = new FakeVectorStore();
        vectorStore.documents = List.of(singleDocument());
        FakeRerankClient rerankClient = new FakeRerankClient(List.of(new RerankItem(0, 0.9)));
        ChunkSearchService searchService = searchService(vectorStore, rerankClient);
        FakeChatModel chatModel = new FakeChatModel();
        chatModel.response = response("我觉得去人民公园喝茶安逸 [1]。", 80, 20, 100);
        ChatGenerationService service = generationService(searchService, chatModel);

        ChatAnswer answer = service.answer(
                7L,
                "张三",
                "周末去哪喝茶？",
                new GenerationParams(5, 0.35, 2, 1000, 3));

        assertThat(answer.answered()).isTrue();
        assertThat(rerankClient.lastTopN).isEqualTo(2);
        assertThat(chatModel.lastPrompt.getSystemMessage().getText())
                .contains("模拟群聊成员")
                .contains("张三");
        assertThat(chatModel.lastPrompt.getUserMessage().getText())
                .contains("周末去哪喝茶？");
    }

    private static ChunkSearchService searchService(FakeVectorStore vectorStore, RerankClient rerankClient) {
        ChunkRetrievalService retriever = new ChunkRetrievalService(vectorStore, new RetrievalOptions(10, 0.0));
        return new ChunkSearchService(
                retriever, rerankClient, new RerankOptions(30, 5), new RetrievalOptions(10, 0.0));
    }

    private static ChatGenerationService generationService(ChunkSearchService searchService, ChatModel chatModel) {
        LengthTokenCounter tokenCounter = new LengthTokenCounter();
        PromptContextBuilder contextBuilder = new PromptContextBuilder(
                tokenCounter, new ContextOptions(1000, 5));
        return new ChatGenerationService(searchService, contextBuilder, ChatClient.create(chatModel), tokenCounter);
    }

    private static Document singleDocument() {
        return Document.builder()
                .id("id-101")
                .text("张三：周末大家去人民公园喝茶吧。")
                .metadata(metadata())
                .score(0.72)
                .build();
    }

    private static Map<String, Object> metadata() {
        LocalDateTime start = LocalDateTime.of(2025, 5, 1, 15, 0);
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("chunk_id", 101);
        metadata.put("corpus_id", 7);
        metadata.put("chunk_index", 1);
        metadata.put("token_count", 20);
        metadata.put("speakers", List.of("张三", "李四"));
        metadata.put("start_ts", (int) start.atZone(CHAT_ZONE).toEpochSecond());
        metadata.put("end_ts", (int) start.plusMinutes(5).atZone(CHAT_ZONE).toEpochSecond());
        return metadata;
    }

    private static ChatResponse response(String text, int prompt, int completion, int total) {
        ChatResponseMetadata metadata = ChatResponseMetadata.builder()
                .model("deepseek-chat")
                .usage(new DefaultUsage(prompt, completion, total))
                .build();
        return new ChatResponse(List.of(new Generation(new AssistantMessage(text))), metadata);
    }

    private static ChatResponse streamResponse(String text, int prompt, int completion, int total) {
        ChatResponseMetadata metadata = ChatResponseMetadata.builder()
                .model("deepseek-chat")
                .usage(new DefaultUsage(prompt, completion, total))
                .build();
        return new ChatResponse(List.of(new Generation(new AssistantMessage(text))), metadata);
    }

    private static class FakeVectorStore implements VectorStore {

        List<Document> documents = List.of();

        @Override
        public void add(List<Document> documents) {
        }

        @Override
        public void delete(List<String> idList) {
        }

        @Override
        public void delete(Filter.Expression filterExpression) {
        }

        @Override
        public List<Document> similaritySearch(SearchRequest request) {
            return documents;
        }
    }

    private static class FakeRerankClient implements RerankClient {

        private final List<RerankItem> results;
        int calls;
        int lastTopN;

        FakeRerankClient(List<RerankItem> results) {
            this.results = results;
        }

        @Override
        public List<RerankItem> rerank(String query, List<String> documents, int topN) {
            calls++;
            lastTopN = topN;
            return results;
        }
    }

    private static class FakeChatModel implements ChatModel {

        int calls;
        int streamCalls;
        Prompt lastPrompt;
        Prompt streamPrompt;
        ChatResponse response;
        RuntimeException failure;
        List<ChatResponse> streamChunks = List.of();
        RuntimeException streamFailure;

        @Override
        public ChatResponse call(Prompt prompt) {
            calls++;
            lastPrompt = prompt;
            if (failure != null) {
                throw failure;
            }
            return response;
        }

        @Override
        public Flux<ChatResponse> stream(Prompt prompt) {
            streamCalls++;
            streamPrompt = prompt;
            if (streamFailure != null) {
                return Flux.error(streamFailure);
            }
            return Flux.fromIterable(streamChunks);
        }
    }

    private static class LengthTokenCounter implements TokenCounter {

        @Override
        public int count(String text) {
            return text == null ? 0 : text.length();
        }

        @Override
        public String truncate(String text, int maxTokens) {
            return text == null ? "" : text.substring(0, Math.min(text.length(), Math.max(0, maxTokens)));
        }

        @Override
        public List<String> split(String text, int maxTokens, int overlapTokens) {
            return List.of(text);
        }
    }
}