package com.chatqy.retrieval;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.filter.Filter;
import org.springframework.ai.vectorstore.filter.Filter.ExpressionType;

class ChunkRetrievalServiceTest {

    private static final ZoneId CHAT_ZONE = ZoneId.of("Asia/Shanghai");

    @Test
    void shouldBuildDefaultSearchRequestAcrossWholeLibraryAndMapDocumentsToChunks() {
        FakeVectorStore vectorStore = new FakeVectorStore();
        LocalDateTime start = LocalDateTime.of(2025, 5, 1, 9, 0);
        vectorStore.documents = List.of(document(
                "11111111-1111-3111-8111-111111111111",
                "切片正文",
                101,
                7,
                3,
                80,
                List.of("张三", "李四"),
                start,
                0.83));
        ChunkRetrievalService service = new ChunkRetrievalService(
                vectorStore, new RetrievalOptions(10, 0.0));

        List<RetrievedChunk> results = service.search("  群里周末去哪玩  ");

        SearchRequest captured = vectorStore.lastRequest;
        assertThat(captured.getQuery()).isEqualTo("群里周末去哪玩");
        assertThat(captured.getTopK()).isEqualTo(10);
        assertThat(captured.getSimilarityThreshold()).isEqualTo(0.0);
        assertThat(captured.getFilterExpression()).isNull();

        assertThat(results).hasSize(1);
        RetrievedChunk chunk = results.get(0);
        assertThat(chunk.pointId()).isEqualTo("11111111-1111-3111-8111-111111111111");
        assertThat(chunk.chunkId()).isEqualTo(101L);
        assertThat(chunk.corpusId()).isEqualTo(7L);
        assertThat(chunk.chunkIndex()).isEqualTo(3);
        assertThat(chunk.text()).isEqualTo("切片正文");
        assertThat(chunk.tokenCount()).isEqualTo(80);
        assertThat(chunk.speakers()).containsExactly("张三", "李四");
        assertThat(chunk.startTime()).isEqualTo(start);
        assertThat(chunk.endTime()).isEqualTo(start.plusMinutes(5));
        assertThat(chunk.score()).isEqualTo(0.83);
    }

    @Test
    void shouldApplyExplicitOptionsAndOnlySpeakerFilter() {
        FakeVectorStore vectorStore = new FakeVectorStore();
        ChunkRetrievalService service = new ChunkRetrievalService(
                vectorStore, new RetrievalOptions(10, 0.0));
        RetrievalRequest request = new RetrievalRequest(
                "上次谁说的", 5, 0.55, List.of("张三", " 李四 ", "张三"));

        service.search(request);

        SearchRequest captured = vectorStore.lastRequest;
        assertThat(captured.getQuery()).isEqualTo("上次谁说的");
        assertThat(captured.getTopK()).isEqualTo(5);
        assertThat(captured.getSimilarityThreshold()).isEqualTo(0.55);

        Filter.Expression filter = captured.getFilterExpression();
        assertThat(filter.type()).isEqualTo(ExpressionType.IN);
        assertThat(((Filter.Key) filter.left()).key()).isEqualTo("speakers");
        assertThat(((Filter.Value) filter.right()).value()).isEqualTo(List.of("张三", "李四"));
        assertThat(request.speakers()).containsExactly("张三", "李四");
    }

    @Test
    void shouldBuildOrOfAndFilterForPersonaScopes() {
        FakeVectorStore vectorStore = new FakeVectorStore();
        ChunkRetrievalService service = new ChunkRetrievalService(
                vectorStore, new RetrievalOptions(10, 0.0));
        RetrievalRequest request = new RetrievalRequest(
                "黄丽萍是谁",
                30,
                0.0,
                List.of(),
                List.of(new SpeakerScope(12L, "小忠哥"), new SpeakerScope(17L, "小忠哥")));

        service.search(request);

        Filter.Expression filter = vectorStore.lastRequest.getFilterExpression();
        assertThat(filter).isNotNull();
        assertThat(filter.type()).isEqualTo(ExpressionType.OR);
        Filter.Expression left = (Filter.Expression) filter.left();
        Filter.Expression right = (Filter.Expression) filter.right();
        assertThat(left.type()).isEqualTo(ExpressionType.AND);
        assertThat(right.type()).isEqualTo(ExpressionType.AND);
        assertThat(filter.toString()).contains("corpus_id").contains("speakers")
                .contains("小忠哥");
    }

    @Test
    void shouldReturnEmptyWithoutCallingVectorStoreWhenPersonaScopeListIsEmpty() {
        FakeVectorStore vectorStore = new FakeVectorStore();
        vectorStore.documents = List.of(document(
                "id-a", "切片", 101, 7, 1, 20, List.of("张三"),
                LocalDateTime.of(2025, 5, 1, 9, 0), 0.8));
        ChunkRetrievalService service = new ChunkRetrievalService(
                vectorStore, new RetrievalOptions(10, 0.0));
        RetrievalRequest request = new RetrievalRequest(
                "问题", 10, 0.0, List.of(), List.of());

        assertThat(service.search(request)).isEmpty();
        assertThat(vectorStore.lastRequest).isNull();
    }

    @Test
    void shouldReturnEmptyListWhenNoDocumentsRetrieved() {
        FakeVectorStore vectorStore = new FakeVectorStore();
        ChunkRetrievalService service = new ChunkRetrievalService(
                vectorStore, new RetrievalOptions(5, 0.0));

        assertThat(service.search("没有命中")).isEmpty();
        assertThat(vectorStore.lastRequest).isNotNull();
    }

    @Test
    void shouldWrapVectorStoreFailureInRetrievalException() {
        FakeVectorStore vectorStore = new FakeVectorStore();
        vectorStore.failure = new IllegalStateException("Qdrant 连接失败");
        ChunkRetrievalService service = new ChunkRetrievalService(
                vectorStore, new RetrievalOptions(5, 0.0));

        assertThatThrownBy(() -> service.search("测试问题"))
                .isInstanceOf(RetrievalException.class)
                .hasMessageContaining("topK=5")
                .hasCauseInstanceOf(IllegalStateException.class);
    }

    @Test
    void shouldRejectInvalidOptionsAndRequests() {
        assertThatThrownBy(() -> new RetrievalOptions(0, 0.0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new RetrievalOptions(5, 1.1))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new RetrievalRequest("  ", 5, 0.0, List.of()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new RetrievalRequest("q", 0, 0.0, List.of()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new RetrievalRequest("q", 5, -0.1, List.of()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(new RetrievalRequest("q", 5, 0.0, null).speakers()).isEmpty();
        assertThat(new RetrievalRequest("q", 5, 0.0, List.of(), null).restrictedToPersona()).isFalse();
        assertThat(new RetrievalRequest("q", 5, 0.0, List.of(), List.of()).restrictedToPersona()).isTrue();
        assertThatThrownBy(() -> new RetrievalOptions(5, 0.0, 0, 60))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new RetrievalOptions(5, 0.0, 30, 0))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private static Document document(
            String id,
            String text,
            int chunkId,
            int corpusId,
            int chunkIndex,
            int tokenCount,
            List<String> speakers,
            LocalDateTime start,
            double score) {
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("chunk_id", chunkId);
        metadata.put("corpus_id", corpusId);
        metadata.put("chunk_index", chunkIndex);
        metadata.put("token_count", tokenCount);
        metadata.put("speakers", speakers);
        metadata.put("start_ts", (int) start.atZone(CHAT_ZONE).toEpochSecond());
        metadata.put("end_ts", (int) start.plusMinutes(5).atZone(CHAT_ZONE).toEpochSecond());
        return Document.builder()
                .id(id)
                .text(text)
                .metadata(metadata)
                .score(score)
                .build();
    }

    private static class FakeVectorStore implements VectorStore {

        List<Document> documents = List.of();
        SearchRequest lastRequest;
        RuntimeException failure;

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
            lastRequest = request;
            if (failure != null) {
                throw failure;
            }
            return documents == null ? new ArrayList<>() : documents;
        }
    }
}