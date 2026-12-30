package com.chatqy.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDateTime;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.chatqy.debug.DebugTrace;
import com.chatqy.generation.ChatAnswer;
import com.chatqy.generation.Citation;
import com.chatqy.generation.TokenUsage;
import com.chatqy.web.dto.ChatMessageResponse;

class ChatResponseSanitizerTest {

    @Test
    void shouldStripCitationMarkersAndKeepOtherText() {
        assertThat(ChatResponseSanitizer.stripCitationMarkers("周末去人民公园喝茶 [1]。"))
                .isEqualTo("周末去人民公园喝茶。");
        assertThat(ChatResponseSanitizer.stripCitationMarkers("第一点[1]；第二点[12]。"))
                .isEqualTo("第一点；第二点。");
        assertThat(ChatResponseSanitizer.stripCitationMarkers("普通方括号 [abc] 保留"))
                .isEqualTo("普通方括号 [abc] 保留");
        assertThat(ChatResponseSanitizer.stripCitationMarkers(null)).isEmpty();
    }

    @Test
    void shouldSanitizeAnswerMessageAndExchangeForNormalButKeepForAdmin() {
        Citation citation = new Citation(
                1, 101L, 7L, 1, "张三：周末喝茶",
                List.of("张三"), LocalDateTime.of(2025, 5, 1, 15, 0),
                LocalDateTime.of(2025, 5, 1, 15, 5), 0.7, 0.9);
        ChatAnswer answer = new ChatAnswer(
                "周末喝茶 [1]。", List.of(citation), new TokenUsage(10, 5, 15),
                "deepseek-chat", 120L, true);

        ChatAnswer hidden = ChatResponseSanitizer.sanitize(answer, false);
        assertThat(hidden.answer()).isEqualTo("周末喝茶。");
        assertThat(hidden.citations()).isEmpty();
        assertThat(hidden.usage()).isEqualTo(answer.usage());
        assertThat(hidden.answered()).isTrue();
        assertThat(ChatResponseSanitizer.sanitize(answer, true)).isSameAs(answer);

        ChatMessageResponse message = new ChatMessageResponse(
                2L, "assistant", "周末喝茶 [1]。", List.of(citation),
                answer.usage(), "deepseek-chat", 120, LocalDateTime.of(2025, 5, 1, 15, 1));
        ChatMessageResponse hiddenMessage = ChatResponseSanitizer.sanitize(message, false);
        assertThat(hiddenMessage.content()).isEqualTo("周末喝茶。");
        assertThat(hiddenMessage.citations()).isEmpty();
        assertThat(ChatResponseSanitizer.sanitize(message, true)).isSameAs(message);

        ChatMessageResponse userMessage = new ChatMessageResponse(
                1L, "user", "问题 [1] 原样", List.of(),
                TokenUsage.ZERO, null, null, LocalDateTime.of(2025, 5, 1, 15, 0));
        assertThat(ChatResponseSanitizer.sanitize(userMessage, false).content()).isEqualTo("问题 [1] 原样");
    }

    @Test
    void shouldStripDebugTraceForNormalUserButKeepForAdmin() {
        DebugTrace trace = new DebugTrace(
                new DebugTrace.RequestInfo("问题", null, List.of(), 0,
                        10, 0.0, 30, 60, 5, 0.2, 1000, 5),
                new DebugTrace.RetrievalInfo(List.of(), List.of(), false, null,
                        List.of(), List.of(), List.of(), List.of(), null, 1),
                new DebugTrace.PromptInfo("sys", "user", "", 0, 0),
                new DebugTrace.GenerationInfo("deepseek-chat", 10, 5, 15, 100, true));
        ChatAnswer answer = new ChatAnswer(
                "回答", List.of(), new TokenUsage(10, 5, 15), "deepseek-chat", 100L, true, trace);
        ChatMessageResponse message = new ChatMessageResponse(
                2L, "assistant", "回答", List.of(), answer.usage(), "deepseek-chat", 100,
                LocalDateTime.of(2025, 5, 1, 15, 1), trace);

        assertThat(ChatResponseSanitizer.sanitize(answer, false).debugTrace()).isNull();
        assertThat(ChatResponseSanitizer.sanitize(answer, true).debugTrace()).isEqualTo(trace);
        assertThat(ChatResponseSanitizer.sanitize(message, false).debugTrace()).isNull();
        assertThat(ChatResponseSanitizer.sanitize(message, true).debugTrace()).isEqualTo(trace);
    }

    @Test
    void shouldFilterMarkersSplitAcrossDeltasWithoutHoldingNormalBrackets() {
        CitationMarkerStreamFilter filter = new CitationMarkerStreamFilter();

        assertThat(filter.accept("周末去[")).isEqualTo("周末去");
        assertThat(filter.accept("1]喝茶 [2")).isEqualTo("喝茶");
        assertThat(filter.accept("]。")).isEqualTo("。");
        assertThat(filter.accept("")).isEmpty();
        assertThat(filter.flush()).isEmpty();

        CitationMarkerStreamFilter plain = new CitationMarkerStreamFilter();
        assertThat(plain.accept("数组[abc]")).isEqualTo("数组[abc]");
        assertThat(plain.accept(" 正常空格")).isEqualTo(" 正常空格");
        assertThat(plain.flush()).isEmpty();

        CitationMarkerStreamFilter trailingSpaceBeforeMarker = new CitationMarkerStreamFilter();
        assertThat(trailingSpaceBeforeMarker.accept("喝茶 ")).isEqualTo("喝茶");
        assertThat(trailingSpaceBeforeMarker.accept("[3]。")).isEqualTo("。");
    }
}