package com.chatqy.generation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.chatqy.importer.chunk.TokenCounter;
import com.chatqy.retrieval.RerankedChunk;
import com.chatqy.retrieval.RetrievedChunk;

class PromptContextBuilderTest {

    private static final LocalDateTime START = LocalDateTime.of(2025, 5, 1, 15, 0);

    @Test
    void shouldFormatBlocksNumberCitationsAndDeduplicateChunks() {
        PromptContextBuilder builder = new PromptContextBuilder(
                new CharTokenCounter(), new ContextOptions(1000, 5));
        RetrievedChunk tea = chunk(101, 1, "张三：周末大家去人民公园喝茶吧", List.of("张三", "李四"), 0.70);
        RetrievedChunk teaDuplicateId = chunk(101, 1, "同一 chunkId 的另一段文本", List.of("张三"), 0.65);
        RetrievedChunk teaDuplicateText = chunk(102, 2, "张三：周末大家去人民公园喝茶吧", List.of("张三"), 0.60);
        RetrievedChunk hotpot = chunk(103, 3, "王五：上次说的那家火锅店叫什么名字", List.of("王五"), 0.40);
        RetrievedChunk blank = chunk(104, 4, "   ", List.of("赵六"), 0.30);
        List<RerankedChunk> ranked = Arrays.asList(
                new RerankedChunk(tea, 0.95, 1, 1),
                new RerankedChunk(teaDuplicateId, 0.80, 2, 2),
                new RerankedChunk(teaDuplicateText, 0.75, 3, 3),
                new RerankedChunk(hotpot, 0.35, 4, 4),
                new RerankedChunk(blank, 0.10, 5, 5),
                null);

        BuiltContext context = builder.build(ranked);

        assertThat(context.citations()).hasSize(2);
        assertThat(context.citations().get(0).index()).isEqualTo(1);
        assertThat(context.citations().get(0).chunkId()).isEqualTo(101L);
        assertThat(context.citations().get(0).speakers()).containsExactly("张三", "李四");
        assertThat(context.citations().get(0).rerankScore()).isEqualTo(0.95);
        assertThat(context.citations().get(1).index()).isEqualTo(2);
        assertThat(context.citations().get(1).chunkId()).isEqualTo(103L);
        assertThat(context.citations().get(1).rerankScore()).isEqualTo(0.35);

        assertThat(context.text())
                .contains("[1] 2025-05-01 15:00~2025-05-01 15:05 | 发言人：张三、李四")
                .contains("张三：周末大家去人民公园喝茶吧")
                .contains("[2] 2025-05-01 15:20~2025-05-01 15:25 | 发言人：王五")
                .contains("王五：上次说的那家火锅店叫什么名字")
                .doesNotContain("同一 chunkId")
                .doesNotContain("[3]");
        assertThat(context.tokenCount()).isEqualTo(context.text().length());
    }

    @Test
    void shouldRespectTokenBudgetAndKeepCitationNumbersContiguous() {
        PromptContextBuilder builder = new PromptContextBuilder(
                new CharTokenCounter(), new ContextOptions(70, 5));
        RetrievedChunk tooLarge = chunk(201, 1, "这是一段很长的内容".repeat(10), List.of("甲"), 0.9);
        RetrievedChunk small = chunk(202, 2, "短内容", List.of("乙"), 0.5);
        List<RerankedChunk> ranked = List.of(
                new RerankedChunk(tooLarge, 0.9, 1, 1),
                new RerankedChunk(small, 0.5, 2, 2));

        BuiltContext context = builder.build(ranked);

        assertThat(context.citations()).hasSize(1);
        assertThat(context.citations().get(0).index()).isEqualTo(1);
        assertThat(context.citations().get(0).chunkId()).isEqualTo(202L);
        assertThat(context.text()).contains("[1]").doesNotContain("[2]");
        assertThat(context.tokenCount()).isLessThanOrEqualTo(70);
    }

    @Test
    void shouldRespectMaxChunksAndHandleEmptyInput() {
        PromptContextBuilder limited = new PromptContextBuilder(
                new CharTokenCounter(), new ContextOptions(5000, 1));
        List<RerankedChunk> ranked = List.of(
                new RerankedChunk(chunk(301, 1, "第一条", List.of("甲"), 0.9), 0.9, 1, 1),
                new RerankedChunk(chunk(302, 2, "第二条", List.of("乙"), 0.8), 0.8, 2, 2));
        assertThat(limited.build(ranked).citations()).hasSize(1);

        PromptContextBuilder builder = new PromptContextBuilder(
                new CharTokenCounter(), new ContextOptions(1000, 5));
        assertThat(builder.build(List.of())).isEqualTo(BuiltContext.empty());
        assertThat(builder.build(null)).isEqualTo(BuiltContext.empty());

        assertThatThrownBy(() -> new ContextOptions(0, 5))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ContextOptions(100, 0))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private static RetrievedChunk chunk(
            long chunkId, int chunkIndex, String text, List<String> speakers, double vectorScore) {
        LocalDateTime start = START.plusMinutes((chunkIndex - 1) * 10L);
        return new RetrievedChunk(
                "point-" + chunkId,
                chunkId,
                7L,
                chunkIndex,
                text,
                20,
                speakers,
                start,
                start.plusMinutes(5),
                vectorScore);
    }

    /** 测试中用字符数近似 token 数，专测上下文预算与编号逻辑，不依赖真实 tokenizer。 */
    private static class CharTokenCounter implements TokenCounter {

        @Override
        public int count(String text) {
            return text == null ? 0 : text.length();
        }

        @Override
        public String truncate(String text, int maxTokens) {
            if (text == null || maxTokens <= 0) {
                return "";
            }
            return text.length() <= maxTokens ? text : text.substring(0, maxTokens);
        }

        @Override
        public List<String> split(String text, int maxTokens, int overlapTokens) {
            if (text == null || text.isEmpty()) {
                return List.of();
            }
            return Arrays.asList(text.split("(?<=\\G.{" + maxTokens + "})"));
        }
    }
}