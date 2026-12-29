package com.chatqy.importer.chunk;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;

import org.junit.jupiter.api.Test;

class JtokkitTokenCounterTest {

    private final JtokkitTokenCounter counter = new JtokkitTokenCounter();

    @Test
    void shouldCountTokensConsistently() {
        assertThat(counter.count(null)).isZero();
        assertThat(counter.count("")).isZero();
        assertThat(counter.count("你好")).isPositive();
        assertThat(counter.count("你好")).isEqualTo(counter.count("你好"));
    }

    @Test
    void shouldTruncateWithinMaxTokens() {
        String text = "这是一段需要被截断的长文本，".repeat(20);

        String truncated = counter.truncate(text, 20);

        assertThat(counter.count(truncated)).isLessThanOrEqualTo(20);
        assertThat(truncated).endsWith("…");
        assertThat(truncated).doesNotContain(text);
        assertThat(counter.truncate("短文本", 20)).isEqualTo("短文本");
        assertThat(counter.truncate("短文本", 0)).isEmpty();
    }

    @Test
    void shouldSplitLongTextIntoTokenWindowsWithOverlap() {
        String text = "这是一段很长的测试文本，用来验证按 token 切分。".repeat(30);

        List<String> pieces = counter.split(text, 40, 10);

        assertThat(pieces.size()).isGreaterThan(1);
        for (String piece : pieces) {
            assertThat(piece).isNotBlank();
            assertThat(counter.count(piece)).isLessThanOrEqualTo(40);
        }
        assertThat(pieces.get(0)).startsWith("这是一段很长的测试文本");
        assertThat(pieces.get(pieces.size() - 1)).endsWith("按 token 切分。");
        assertThat(String.join("", pieces).length()).isGreaterThan(text.length());
    }

    @Test
    void shouldNotSplitSurrogatePairsOrThrowOnEmoji() {
        String text = "表情😀测试🚀内容".repeat(50);

        String truncated = counter.truncate(text, 12);
        List<String> pieces = counter.split(text, 20, 5);

        assertThat(counter.count(truncated)).isLessThanOrEqualTo(12);
        assertThat(pieces).allSatisfy(piece -> {
            assertThat(counter.count(piece)).isLessThanOrEqualTo(20);
            assertThat(piece.codePoints().noneMatch(cp -> cp == 0xFFFD)).isTrue();
        });
    }

    @Test
    void shouldRejectInvalidSplitArguments() {
        assertThatThrownBy(() -> counter.split("abc", 0, 0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> counter.split("abc", 10, 10))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> counter.split("abc", 10, -1))
                .isInstanceOf(IllegalArgumentException.class);
    }
}