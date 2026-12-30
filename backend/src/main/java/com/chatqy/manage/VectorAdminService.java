package com.chatqy.manage;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

import jakarta.annotation.PreDestroy;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import com.chatqy.indexing.ChunkVectorIndexService;
import com.chatqy.indexing.VectorIndexResult;
import com.chatqy.runtime.RuntimeConfigEntry;
import com.chatqy.runtime.RuntimeConfigRepository;
import com.chatqy.runtime.RuntimeConfigService;

/** 向量管理：切片查看、异步索引任务、HNSW 参数配置。 */
@Service
public class VectorAdminService {

    private static final Logger log = LoggerFactory.getLogger(VectorAdminService.class);

    private static final String KEY_HNSW_M = "index.hnsw_m";
    private static final String KEY_HNSW_EF_CONSTRUCT = "index.hnsw_ef_construct";
    private static final String KEY_HNSW_EF_SEARCH = "index.hnsw_ef_search";
    private static final String CONFIG_TYPE_INDEX = "index";
    private static final String EF_SEARCH_NOTE =
            "ef_search 已持久化到 runtime_config；当前 Spring AI QdrantVectorStore 未暴露查询级 hnsw_ef 参数，检索暂未应用该值。";

    private final ManageRepository repository;
    private final ChunkVectorIndexService indexService;
    private final RuntimeConfigRepository configRepository;
    private final QdrantAdminClient qdrantAdminClient;
    private final ExecutorService executor = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "chatqy-vector-indexer");
        thread.setDaemon(true);
        return thread;
    });
    private final Map<Long, JobState> jobs = new ConcurrentHashMap<>();

    public VectorAdminService(
            ManageRepository repository,
            ChunkVectorIndexService indexService,
            RuntimeConfigRepository configRepository,
            QdrantAdminClient qdrantAdminClient) {
        this.repository = repository;
        this.indexService = indexService;
        this.configRepository = configRepository;
        this.qdrantAdminClient = qdrantAdminClient;
    }

    public ChunkPage listChunks(long corpusId, String status, String keyword, int page, int size) {
        requireCorpus(corpusId);
        if (status != null && !status.isBlank()
                && !List.of("pending", "indexed", "failed").contains(status.trim())) {
            throw new IllegalArgumentException("status 只能是 pending / indexed / failed");
        }
        return repository.listChunks(corpusId, status, keyword, page, size);
    }

    public ChunkStatusCounts chunkStats(long corpusId) {
        requireCorpus(corpusId);
        return repository.chunkStatusCounts(corpusId);
    }

    /** 启动异步向量化任务，立即返回当前任务状态；同一语料已有运行中任务时直接返回它。 */
    public IndexJobStatus startIndexing(long corpusId, boolean retryFailed) {
        requireCorpus(corpusId);
        AtomicBoolean started = new AtomicBoolean(false);
        JobState state = jobs.compute(corpusId, (id, existing) -> {
            if (existing != null && "RUNNING".equals(existing.state)) {
                return existing;
            }
            started.set(true);
            return new JobState("RUNNING", null, null, null, LocalDateTime.now(), null);
        });
        if (started.get()) {
            executor.submit(() -> runIndexing(corpusId, retryFailed));
        }
        return toStatus(corpusId, state);
    }

    public IndexJobStatus status(long corpusId) {
        requireCorpus(corpusId);
        JobState state = jobs.get(corpusId);
        if (state == null) {
            return new IndexJobStatus(
                    corpusId, "IDLE", null, null, null, null, null,
                    repository.chunkStatusCounts(corpusId));
        }
        return toStatus(corpusId, state);
    }

    private void runIndexing(long corpusId, boolean retryFailed) {
        ChunkStatusCounts before = repository.chunkStatusCounts(corpusId);
        int expected = retryFailed
                ? Math.toIntExact(before.pending() + before.failed())
                : Math.toIntExact(before.pending());
        updateState(corpusId, new JobState(
                "RUNNING", 0L, expected, null, jobs.get(corpusId).startedAt(), null));
        try {
            VectorIndexResult result = retryFailed
                    ? indexService.retryFailed(corpusId)
                    : indexService.indexPending(corpusId);
            updateState(corpusId, new JobState(
                    "COMPLETED", (long) result.indexedCount(), expected, null,
                    jobs.get(corpusId).startedAt(), LocalDateTime.now()));
            log.info("语料 {} 后台向量化完成：处理 {} 条", corpusId, result.indexedCount());
        } catch (RuntimeException ex) {
            log.warn("语料 {} 后台向量化失败：{}", corpusId, ex.getMessage());
            ChunkStatusCounts after = repository.chunkStatusCounts(corpusId);
            long processed = Math.max(0, expected - Math.toIntExact(after.pending() + after.failed()));
            updateState(corpusId, new JobState(
                    "FAILED", processed, expected, safeMessage(ex),
                    jobs.get(corpusId).startedAt(), LocalDateTime.now()));
        }
    }

    private void updateState(long corpusId, JobState state) {
        jobs.put(corpusId, state);
    }

    private IndexJobStatus toStatus(long corpusId, JobState state) {
        return new IndexJobStatus(
                corpusId,
                state.state,
                state.processed,
                state.expected,
                state.errorMessage,
                state.startedAt,
                state.finishedAt,
                repository.chunkStatusCounts(corpusId));
    }

    public VectorSettings getVectorSettings() {
        Map<String, RuntimeConfigEntry> entries = new ConcurrentHashMap<>();
        for (RuntimeConfigEntry entry : configRepository.findByScope(
                RuntimeConfigService.SCOPE_GLOBAL, RuntimeConfigService.GLOBAL_SCOPE_ID)) {
            entries.put(entry.configKey(), entry);
        }
        int m = parseInt(entries.get(KEY_HNSW_M), 16);
        int efConstruct = parseInt(entries.get(KEY_HNSW_EF_CONSTRUCT), 100);
        int efSearch = parseInt(entries.get(KEY_HNSW_EF_SEARCH), 128);
        LocalDateTime updatedAt = null;
        for (String key : List.of(KEY_HNSW_M, KEY_HNSW_EF_CONSTRUCT, KEY_HNSW_EF_SEARCH)) {
            RuntimeConfigEntry entry = entries.get(key);
            if (entry != null && (updatedAt == null || entry.updatedAt().isAfter(updatedAt))) {
                updatedAt = entry.updatedAt();
            }
        }
        return new VectorSettings(m, efConstruct, efSearch, updatedAt, EF_SEARCH_NOTE);
    }

    /** 先调用 Qdrant 更新 m / ef_construct，成功后再写入 runtime_config（含 ef_search）。 */
    public VectorSettings updateVectorSettings(int m, int efConstruct, int efSearch) {
        if (m < 4 || m > 64) {
            throw new IllegalArgumentException("m 必须在 [4, 64] 范围内");
        }
        if (efConstruct < 4 || efConstruct > 1000) {
            throw new IllegalArgumentException("ef_construct 必须在 [4, 1000] 范围内");
        }
        if (efSearch < 4 || efSearch > 1000) {
            throw new IllegalArgumentException("ef_search 必须在 [4, 1000] 范围内");
        }
        qdrantAdminClient.updateHnsw(m, efConstruct);
        configRepository.upsert(RuntimeConfigService.SCOPE_GLOBAL, RuntimeConfigService.GLOBAL_SCOPE_ID,
                CONFIG_TYPE_INDEX, KEY_HNSW_M, String.valueOf(m));
        configRepository.upsert(RuntimeConfigService.SCOPE_GLOBAL, RuntimeConfigService.GLOBAL_SCOPE_ID,
                CONFIG_TYPE_INDEX, KEY_HNSW_EF_CONSTRUCT, String.valueOf(efConstruct));
        configRepository.upsert(RuntimeConfigService.SCOPE_GLOBAL, RuntimeConfigService.GLOBAL_SCOPE_ID,
                CONFIG_TYPE_INDEX, KEY_HNSW_EF_SEARCH, String.valueOf(efSearch));
        return getVectorSettings();
    }

    private CorpusSummary requireCorpus(long corpusId) {
        return repository.findCorpus(corpusId)
                .orElseThrow(() -> new ManageResourceNotFoundException("语料不存在: " + corpusId));
    }

    private static int parseInt(RuntimeConfigEntry entry, int defaultValue) {
        if (entry == null || entry.configValue() == null) {
            return defaultValue;
        }
        try {
            return Integer.parseInt(entry.configValue().trim());
        } catch (NumberFormatException ex) {
            return defaultValue;
        }
    }

    private static String safeMessage(Throwable ex) {
        String message = ex.getMessage();
        return message == null || message.isBlank() ? ex.getClass().getSimpleName() : message;
    }

    @PreDestroy
    public void shutdown() {
        executor.shutdownNow();
    }

    private record JobState(
            String state,
            Long processed,
            Integer expected,
            String errorMessage,
            LocalDateTime startedAt,
            LocalDateTime finishedAt) {
    }
}