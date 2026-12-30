package com.chatqy.generation;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import org.springframework.stereotype.Component;

import com.chatqy.importer.chunk.TokenCounter;
import com.chatqy.retrieval.RerankedChunk;
import com.chatqy.retrieval.RetrievedChunk;

/**
 * 把 rerank 后的切片组装成带编号的上下文。
 *
 * <p>规则：
 * - 按 rerank 排名顺序处理，同一 chunkId 或相同正文只保留一次；
 * - 跳过空白正文，最多取 maxChunks 片；
 * - 按 TokenCounter 控制上下文总 token 预算，放不下的切片跳过；
 * - 只有最终进入上下文的切片才获得引用编号，编号从 [1] 连续递增。</p>
 */
@Component
public class PromptContextBuilder {

    private static final DateTimeFormatter TIME_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    private final TokenCounter tokenCounter;
    private final ContextOptions options;

    public PromptContextBuilder(TokenCounter tokenCounter, ContextOptions options) {
        this.tokenCounter = Objects.requireNonNull(tokenCounter, "tokenCounter 不能为空");
        this.options = Objects.requireNonNull(options, "options 不能为空");
    }

    public BuiltContext build(List<RerankedChunk> rankedChunks) {
        return build(rankedChunks, options);
    }

    /** 使用调用方传入的预算参数，便于会话级覆盖 context 配置。 */
    public BuiltContext build(List<RerankedChunk> rankedChunks, ContextOptions overrideOptions) {
        Objects.requireNonNull(overrideOptions, "overrideOptions 不能为空");
        if (rankedChunks == null || rankedChunks.isEmpty()) {
            return BuiltContext.empty();
        }

        List<String> blocks = new ArrayList<>();
        List<Citation> citations = new ArrayList<>();
        Set<Long> seenChunkIds = new HashSet<>();
        Set<String> seenTexts = new HashSet<>();

        for (RerankedChunk ranked : rankedChunks) {
            if (ranked == null || ranked.chunk() == null) {
                continue;
            }
            RetrievedChunk chunk = ranked.chunk();
            if (chunk.text() == null || chunk.text().isBlank()) {
                continue;
            }
            String normalizedText = chunk.text().strip();
            if (!seenChunkIds.add(chunk.chunkId()) || !seenTexts.add(normalizedText)) {
                continue;
            }
            if (citations.size() >= overrideOptions.maxChunks()) {
                break;
            }

            int citationIndex = citations.size() + 1;
            String block = formatBlock(citationIndex, chunk, normalizedText);
            String candidateText = blocks.isEmpty()
                    ? block
                    : String.join("\n\n", blocks) + "\n\n" + block;
            if (tokenCounter.count(candidateText) > overrideOptions.maxTokens()) {
                continue;
            }

            blocks.add(block);
            citations.add(new Citation(
                    citationIndex,
                    chunk.chunkId(),
                    chunk.corpusId(),
                    chunk.chunkIndex(),
                    normalizedText,
                    chunk.speakers(),
                    chunk.startTime(),
                    chunk.endTime(),
                    chunk.score(),
                    ranked.rerankScore()));
        }

        String contextText = String.join("\n\n", blocks);
        return new BuiltContext(contextText, citations, tokenCounter.count(contextText));
    }

    private String formatBlock(int index, RetrievedChunk chunk, String text) {
        String timeRange = formatTimeRange(chunk.startTime(), chunk.endTime());
        String speakers = chunk.speakers().isEmpty() ? "未知" : String.join("、", chunk.speakers());
        return "[" + index + "] " + timeRange + " | 发言人：" + speakers + "\n" + text;
    }

    private static String formatTimeRange(LocalDateTime start, LocalDateTime end) {
        if (start == null) {
            return "未知时间";
        }
        String startText = TIME_FORMAT.format(start);
        if (end == null || end.equals(start)) {
            return startText;
        }
        return startText + "~" + TIME_FORMAT.format(end);
    }
}