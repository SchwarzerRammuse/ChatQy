package com.chatqy.importer.chunk;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

import com.chatqy.importer.markdown.ChatMessage;
import com.chatqy.importer.markdown.MarkdownChatParser;
import com.chatqy.importer.markdown.MessageType;
import com.chatqy.importer.markdown.ParsedChat;
import com.chatqy.importer.markdown.QuoteBlock;

class ChatChunkerTest {

    private final JtokkitTokenCounter tokenCounter = new JtokkitTokenCounter();

    private ChatChunker chunker(ChunkingOptions options) {
        return new ChatChunker(tokenCounter, options);
    }

    @Test
    void shouldSplitBySessionGapAndCrossDay() {
        LocalDateTime day1 = LocalDateTime.of(2025, 5, 1, 10, 0);
        LocalDateTime day2 = LocalDateTime.of(2025, 5, 2, 0, 10);
        List<ChatMessage> messages = List.of(
                text(1, day1, "张三", "第一条"),
                text(2, day1.plusMinutes(30), "李四", "第二条，正好间隔30分钟"),
                text(3, day1.plusMinutes(61), "王五", "第三条，间隔超过30分钟"),
                text(4, day2, "张三", "第四条，跨天"));

        List<ChatChunk> chunks = chunker(ChunkingOptions.defaults()).chunk(messages);

        assertThat(chunks).hasSize(3);
        assertThat(chunks).extracting(ChatChunk::index).containsExactly(1, 2, 3);
        assertThat(chunks).extracting(ChatChunk::messageSeqs)
                .containsExactly(List.of(1, 2), List.of(3), List.of(4));
        assertThat(chunks.get(0).startTime()).isEqualTo(day1);
        assertThat(chunks.get(0).endTime()).isEqualTo(day1.plusMinutes(30));
        assertThat(chunks.get(0).speakers()).containsExactly("张三", "李四");
        assertThat(chunks.get(2).speakers()).containsExactly("张三");
    }

    @Test
    void shouldOnlyChunkIndexableTextMessages() {
        LocalDateTime time = LocalDateTime.of(2025, 5, 1, 10, 0);
        List<ChatMessage> messages = List.of(
                text(1, time, "张三", "正常文本"),
                new ChatMessage(2, time.toLocalDate(), time.toLocalTime(), time, "李四",
                        "[图片]", "[图片]", null, List.of(), MessageType.MEDIA, true, false, 1),
                new ChatMessage(3, null, null, null, null,
                        "不完整", "不完整", null, List.of(), MessageType.INCOMPLETE, false, true, 1),
                new ChatMessage(4, time.toLocalDate(), time.toLocalTime(), time, "王五",
                        "", "", null, List.of(), MessageType.EMPTY, false, false, 1),
                text(5, time.plusMinutes(1), "赵六", "另一条正常文本"));

        List<ChatChunk> chunks = chunker(ChunkingOptions.defaults()).chunk(messages);

        assertThat(chunks).hasSize(1);
        assertThat(chunks.get(0).messageSeqs()).containsExactly(1, 5);
        assertThat(chunks.get(0).text()).doesNotContain("[图片]").doesNotContain("不完整");
        assertThat(chunks.get(0).speakers()).containsExactly("张三", "赵六");
    }

    @Test
    void shouldParseAndChunkSampleFixtureWithoutSystemEventsOrPlaceholders() throws Exception {
        ParsedChat parsed = new MarkdownChatParser().parse(
                Path.of("src/test/resources/fixtures/sample-chat.md"));

        List<ChatChunk> chunks = chunker(ChunkingOptions.defaults()).chunk(parsed.messages());

        assertThat(chunks).hasSize(2);
        assertThat(chunks.get(0).messageSeqs()).containsExactly(1, 2, 3);
        assertThat(chunks.get(0).text())
                .contains("[2025-05-01 09:01] 李四：收到，+1")
                .contains("↳ 引用 张三(9:00)：大家好")
                .doesNotContain("撤回了一条消息");
        assertThat(chunks.get(0).speakers()).containsExactly("张三", "李四", "王五");

        // 第二天的 [图片] 是纯占位符不进切片，[表情] 好的 含文本，保留。
        assertThat(chunks.get(1).messageSeqs()).containsExactly(5);
        assertThat(chunks.get(1).text()).contains("[表情] 好的");
    }

    @Test
    void shouldRespectTokenBudgetAndCarryBoundedOverlap() {
        ChunkingOptions options = new ChunkingOptions(30, 40, 80, 2, 60, 60);
        LocalDateTime base = LocalDateTime.of(2025, 5, 1, 10, 0);
        List<ChatMessage> messages = new ArrayList<>();
        for (int i = 1; i <= 8; i++) {
            messages.add(text(i, base.plusMinutes(i), "群友" + (i % 2), "测试消息" + i));
        }

        List<ChatChunk> chunks = chunker(options).chunk(messages);

        assertThat(chunks.size()).isGreaterThanOrEqualTo(2);
        Set<Integer> allSeqs = new HashSet<>();
        for (int i = 0; i < chunks.size(); i++) {
            ChatChunk chunk = chunks.get(i);
            assertThat(chunk.index()).isEqualTo(i + 1);
            assertThat(chunk.tokenCount()).isPositive();
            assertThat(chunk.tokenCount()).isLessThanOrEqualTo(options.maxTokens());
            assertThat(chunk.tokenCount()).isEqualTo(tokenCounter.count(chunk.text()));
            assertThat(chunk.startTime()).isBeforeOrEqualTo(chunk.endTime());
            assertThat(chunk.contentHash()).hasSize(64);
            allSeqs.addAll(chunk.messageSeqs());

            if (i > 0) {
                ChatChunk previous = chunks.get(i - 1);
                List<Integer> intersection = new ArrayList<>(chunk.messageSeqs());
                intersection.retainAll(previous.messageSeqs());
                assertThat(intersection).isNotEmpty();
                assertThat(intersection.size()).isLessThanOrEqualTo(options.overlapMessages());
                // 重叠消息必须同时是上一切片的尾部和新切片开头的连续片段。
                assertThat(previous.messageSeqs()
                        .subList(previous.messageSeqs().size() - intersection.size(),
                                previous.messageSeqs().size()))
                        .containsExactlyElementsOf(intersection);
                assertThat(chunk.messageSeqs().subList(0, intersection.size()))
                        .containsExactlyElementsOf(intersection);
            }
        }
        assertThat(allSeqs).containsExactlyInAnyOrder(1, 2, 3, 4, 5, 6, 7, 8);
    }

    @Test
    void shouldSplitLongSingleMessageWithinMaxTokens() {
        ChunkingOptions options = new ChunkingOptions(30, 50, 80, 2, 15, 60);
        LocalDateTime time = LocalDateTime.of(2025, 5, 1, 12, 0);
        String longContent = "这是一段很长很长的消息内容，用于验证单条消息超过上限时的窗口切分。".repeat(20);
        ChatMessage message = text(1, time, "张三", longContent);

        List<ChatChunk> chunks = chunker(options).chunk(List.of(message));

        assertThat(chunks.size()).isGreaterThan(1);
        for (int i = 0; i < chunks.size(); i++) {
            ChatChunk chunk = chunks.get(i);
            assertThat(chunk.index()).isEqualTo(i + 1);
            assertThat(chunk.tokenCount()).isLessThanOrEqualTo(options.maxTokens());
            assertThat(chunk.messageSeqs()).containsExactly(1);
            assertThat(chunk.speakers()).containsExactly("张三");
            assertThat(chunk.startTime()).isEqualTo(time);
            assertThat(chunk.endTime()).isEqualTo(time);
        }
        assertThat(chunks.get(0).text()).startsWith("[2025-05-01 12:00] 张三：");
        assertThat(chunks.get(0).text()).contains("这是一段很长很长的消息内容");
        assertThat(chunks.get(chunks.size() - 1).text()).contains("窗口切分。");
    }

    @Test
    void shouldFormatQuoteAndTruncateLongQuoteText() {
        ChunkingOptions options = new ChunkingOptions(30, 300, 450, 2, 60, 10);
        LocalDateTime time = LocalDateTime.of(2025, 5, 1, 9, 5);
        String longQuote = "引用内容".repeat(50);
        ChatMessage message = new ChatMessage(
                1,
                time.toLocalDate(),
                time.toLocalTime(),
                time,
                "张三",
                "我的回复",
                "我的回复",
                new QuoteBlock("李四", null, LocalTime.of(9, 0), longQuote),
                List.of(),
                MessageType.TEXT,
                false,
                false,
                1);

        List<ChatChunk> chunks = chunker(options).chunk(List.of(message));

        assertThat(chunks).hasSize(1);
        String text = chunks.get(0).text();
        assertThat(text).startsWith("[2025-05-01 09:05] 张三：我的回复");
        assertThat(text).contains("\n↳ 引用 李四(9:00)：");
        assertThat(text).endsWith("…");
        assertThat(text).doesNotContain(longQuote);

        // 引用头约 9 个 token，正文截断预算 10 个 token。
        assertThat(tokenCounter.count(text.substring(text.indexOf('：', text.indexOf("(9:00)")) + 1)))
                .isLessThanOrEqualTo(10);
    }

    @Test
    void shouldFormatQuoteDateWhenQuoteHasDateTime() {
        LocalDateTime time = LocalDateTime.of(2025, 5, 1, 9, 5);
        ChatMessage message = new ChatMessage(
                1,
                time.toLocalDate(),
                time.toLocalTime(),
                time,
                "张三",
                "回复",
                "回复",
                new QuoteBlock("李四", LocalDate.of(2025, 4, 30), LocalTime.of(22, 0), "昨天的原话"),
                List.of(),
                MessageType.TEXT,
                false,
                false,
                1);

        List<ChatChunk> chunks = chunker(ChunkingOptions.defaults()).chunk(List.of(message));

        assertThat(chunks).hasSize(1);
        assertThat(chunks.get(0).text())
                .contains("[2025-05-01 09:05] 张三：回复")
                .contains("\n↳ 引用 李四(2025-04-30 22:00)：昨天的原话");
    }

    @Test
    void shouldReturnEmptyWhenNoIndexableMessages() {
        LocalDateTime time = LocalDateTime.of(2025, 5, 1, 10, 0);
        List<ChatMessage> messages = List.of(
                new ChatMessage(1, time.toLocalDate(), time.toLocalTime(), time, "李四",
                        "[图片]", "[图片]", null, List.of(), MessageType.MEDIA, true, false, 1),
                new ChatMessage(2, time.toLocalDate(), time.toLocalTime(), time, "李四",
                        "", "", null, List.of(), MessageType.EMPTY, false, false, 2));

        assertThat(chunker(ChunkingOptions.defaults()).chunk(messages)).isEmpty();
        assertThat(chunker(ChunkingOptions.defaults()).chunk(List.of())).isEmpty();
        assertThat(chunker(ChunkingOptions.defaults()).chunk(null)).isEmpty();
    }

    private static ChatMessage text(int seq, LocalDateTime time, String speaker, String content) {
        return new ChatMessage(
                seq,
                time.toLocalDate(),
                time.toLocalTime(),
                time,
                speaker,
                content,
                content,
                null,
                List.of(),
                MessageType.TEXT,
                false,
                false,
                1);
    }
}