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

import com.chatqy.rerank.RerankClient;
import com.chatqy.rerank.RerankException;
import com.chatqy.rerank.RerankItem;
import com.chatqy.rerank.RerankOptions;

class ChunkSearchServiceTest {

    private static final ZoneId CHAT_ZONE = ZoneId.of("Asia/Shanghai");

    @Test
    void shouldRecallCoarseCandidatesAcrossWholeLibraryThenRerankAndTruncateToTopN() {
        FakeVectorStore vectorStore = new FakeVectorStore();
        vectorStore.documents = List.of(
                document("id-a", 101, "切片A"),
                document("id-b", 102, "切片B"),
                document("id-c", 103, "切片C"));
        ChunkRetrievalService retriever = new ChunkRetrievalService(
                vectorStore, new RetrievalOptions(10, 0.0));
        FakeRerankClient rerankClient = new FakeRerankClient(List.of(
                new RerankItem(2, 0.92),
                new RerankItem(0, 0.70),
                new RerankItem(1, 0.20)));
        ChunkSearchService service = new ChunkSearchService(
                retriever,
                rerankClient,
                new RerankOptions(30, 2),
                new RetrievalOptions(10, 0.0));

        List<RerankedChunk> results = service.search("周末去哪喝茶");

        assertThat(vectorStore.lastRequest.getQuery()).isEqualTo("周末去哪喝茶");
        assertThat(vectorStore.lastRequest.getTopK()).isEqualTo(30);
        assertThat(vectorStore.lastRequest.getSimilarityThreshold()).isEqualTo(0.0);
        assertThat(vectorStore.lastRequest.getFilterExpression()).isNull();
        assertThat(rerankClient.lastQuery).isEqualTo("周末去哪喝茶");
        assertThat(rerankClient.lastDocuments).containsExactly("切片A", "切片B", "切片C");
        assertThat(rerankClient.lastTopN).isEqualTo(2);

        assertThat(results).hasSize(2);
        assertThat(results.get(0).chunk().chunkId()).isEqualTo(103L);
        assertThat(results.get(0).rerankScore()).isEqualTo(0.92);
        assertThat(results.get(0).vectorRank()).isEqualTo(3);
        assertThat(results.get(0).rerankRank()).isEqualTo(1);
        assertThat(results.get(1).chunk().chunkId()).isEqualTo(101L);
        assertThat(results.get(1).rerankScore()).isEqualTo(0.70);
        assertThat(results.get(1).vectorRank()).isEqualTo(1);
        assertThat(results.get(1).rerankRank()).isEqualTo(2);
    }

    @Test
    void shouldPassExplicitRetrievalOptionsAndTopNToPipeline() {
        FakeVectorStore vectorStore = new FakeVectorStore();
        vectorStore.documents = List.of(document("id-a", 101, "张三的发言"));
        ChunkRetrievalService retriever = new ChunkRetrievalService(
                vectorStore, new RetrievalOptions(10, 0.0));
        FakeRerankClient rerankClient = new FakeRerankClient(List.of(new RerankItem(0, 0.88)));
        ChunkSearchService service = new ChunkSearchService(
                retriever,
                rerankClient,
                new RerankOptions(30, 5),
                new RetrievalOptions(10, 0.0));
        RetrievalRequest coarseRequest = new RetrievalRequest(
                "上次谁说的", 20, 0.3, List.of("张三"));

        List<RerankedChunk> results = service.search(coarseRequest, 1);

        assertThat(vectorStore.lastRequest.getTopK()).isEqualTo(20);
        assertThat(vectorStore.lastRequest.getSimilarityThreshold()).isEqualTo(0.3);
        Filter.Expression filter = vectorStore.lastRequest.getFilterExpression();
        assertThat(filter.type()).isEqualTo(Filter.ExpressionType.IN);
        assertThat(rerankClient.lastTopN).isEqualTo(1);
        assertThat(results).hasSize(1);
        assertThat(results.get(0).chunk().speakers()).containsExactly("张三");
    }

    @Test
    void shouldSkipRerankWhenCoarseRecallReturnsEmpty() {
        FakeVectorStore vectorStore = new FakeVectorStore();
        vectorStore.documents = List.of();
        ChunkRetrievalService retriever = new ChunkRetrievalService(
                vectorStore, new RetrievalOptions(10, 0.0));
        FakeRerankClient rerankClient = new FakeRerankClient(List.of());
        ChunkSearchService service = new ChunkSearchService(
                retriever,
                rerankClient,
                new RerankOptions(30, 5),
                new RetrievalOptions(10, 0.0));

        assertThat(service.search("没有命中")).isEmpty();
        assertThat(rerankClient.calls).isZero();
    }

    @Test
    void shouldPropagateRerankFailure() {
        FakeVectorStore vectorStore = new FakeVectorStore();
        vectorStore.documents = List.of(document("id-a", 101, "切片A"));
        ChunkRetrievalService retriever = new ChunkRetrievalService(
                vectorStore, new RetrievalOptions(10, 0.0));
        FakeRerankClient rerankClient = new FakeRerankClient(List.of());
        rerankClient.failure = new RerankException("模拟 rerank 失败");
        ChunkSearchService service = new ChunkSearchService(
                retriever,
                rerankClient,
                new RerankOptions(30, 5),
                new RetrievalOptions(10, 0.0));

        assertThatThrownBy(() -> service.search("问题"))
                .isInstanceOf(RerankException.class)
                .hasMessageContaining("模拟 rerank 失败");
    }

    @Test
    void shouldRejectInvalidRerankOptionsAndTopN() {
        assertThatThrownBy(() -> new RerankOptions(0, 5))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new RerankOptions(5, 0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new RerankOptions(5, 6))
                .isInstanceOf(IllegalArgumentException.class);

        ChunkRetrievalService retriever = new ChunkRetrievalService(
                new FakeVectorStore(), new RetrievalOptions(10, 0.0));
        ChunkSearchService service = new ChunkSearchService(
                retriever,
                new FakeRerankClient(List.of()),
                new RerankOptions(30, 5),
                new RetrievalOptions(10, 0.0));
        assertThatThrownBy(() -> service.search(
                new RetrievalRequest("问题", 20, 0.0, List.of()), 0))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private static Document document(String id, int chunkId, String text) {
        LocalDateTime start = LocalDateTime.of(2025, 5, 1, 15, 0);
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("chunk_id", chunkId);
        metadata.put("corpus_id", 7);
        metadata.put("chunk_index", chunkId - 100);
        metadata.put("token_count", 20);
        metadata.put("speakers", List.of("张三"));
        metadata.put("start_ts", (int) start.atZone(CHAT_ZONE).toEpochSecond());
        metadata.put("end_ts", (int) start.plusMinutes(5).atZone(CHAT_ZONE).toEpochSecond());
        return Document.builder()
                .id(id)
                .text(text)
                .metadata(metadata)
                .score(0.6)
                .build();
    }

    private static class FakeVectorStore implements VectorStore {

        List<Document> documents = List.of();
        SearchRequest lastRequest;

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
            return documents == null ? new ArrayList<>() : documents;
        }
    }

    private static class FakeRerankClient implements RerankClient {

        private final List<RerankItem> results;
        int calls;
        String lastQuery;
        List<String> lastDocuments;
        int lastTopN;
        RuntimeException failure;

        FakeRerankClient(List<RerankItem> results) {
            this.results = results;
        }

        @Override
        public List<RerankItem> rerank(String query, List<String> documents, int topN) {
            calls++;
            lastQuery = query;
            lastDocuments = documents;
            lastTopN = topN;
            if (failure != null) {
                throw failure;
            }
            return results;
        }
    }
}