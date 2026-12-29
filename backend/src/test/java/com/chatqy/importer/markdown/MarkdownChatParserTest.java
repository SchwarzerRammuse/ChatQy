package com.chatqy.importer.markdown;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;

import org.junit.jupiter.api.Test;

class MarkdownChatParserTest {

    private final MarkdownChatParser parser = new MarkdownChatParser();

    @Test
    void shouldParseFrontmatterAndMessagesInOrder() throws Exception {
        ParsedChat parsed = parser.parse(Path.of("src/test/resources/fixtures/sample-chat.md"));

        assertThat(parsed.meta().title()).isEqualTo("测试群");
        assertThat(parsed.meta().platform()).isEqualTo("wechat");
        assertThat(parsed.meta().conversationId()).isEqualTo("test@chatroom");
        assertThat(parsed.meta().declaredMessageCount()).isEqualTo(6);
        assertThat(parsed.warnings()).isEmpty();
        assertThat(parsed.messages()).hasSize(5);

        ChatMessage first = parsed.messages().get(0);
        assertThat(first.seq()).isEqualTo(1);
        assertThat(first.date()).isEqualTo(LocalDate.of(2025, 5, 1));
        assertThat(first.time()).isEqualTo(LocalTime.of(9, 0));
        assertThat(first.messageTime()).isEqualTo(LocalDateTime.of(2025, 5, 1, 9, 0));
        assertThat(first.speaker()).isEqualTo("张三");
        assertThat(first.contentText()).isEqualTo("大家好");
        assertThat(first.type()).isEqualTo(MessageType.TEXT);
        assertThat(first.placeholder()).isFalse();
        assertThat(first.incomplete()).isFalse();
        assertThat(first.quote()).isNull();
    }

    @Test
    void shouldExtractQuoteBlockFromMessageBody() throws Exception {
        ParsedChat parsed = parser.parse(Path.of("src/test/resources/fixtures/sample-chat.md"));

        ChatMessage reply = parsed.messages().get(1);
        assertThat(reply.seq()).isEqualTo(2);
        assertThat(reply.speaker()).isEqualTo("李四");
        assertThat(reply.contentText()).isEqualTo("收到，+1");
        assertThat(reply.contentRaw()).contains("引用 张三");
        assertThat(reply.quote()).isNotNull();
        assertThat(reply.quote().sender()).isEqualTo("张三");
        assertThat(reply.quote().date()).isNull();
        assertThat(reply.quote().time()).isEqualTo(LocalTime.of(9, 0));
        assertThat(reply.quote().text()).isEqualTo("大家好");
    }

    @Test
    void shouldParseQuoteVariantsWithoutTimeAndWithFullDateTime() {
        ParsedChat parsed = parser.parse("""
                ## 2025-01-01

                **10:00 · A**

                > **引用 B**
                >
                > 旧消息

                回复 1

                **10:01 · B**

                > **引用 A（2025-01-01 10:00）**
                >
                > 旧消息

                回复 2
                """);

        assertThat(parsed.messages()).hasSize(2);

        QuoteBlock noTimeQuote = parsed.messages().get(0).quote();
        assertThat(noTimeQuote).isNotNull();
        assertThat(noTimeQuote.sender()).isEqualTo("B");
        assertThat(noTimeQuote.date()).isNull();
        assertThat(noTimeQuote.time()).isNull();
        assertThat(noTimeQuote.text()).isEqualTo("旧消息");
        assertThat(parsed.messages().get(0).contentText()).isEqualTo("回复 1");

        QuoteBlock fullDateTimeQuote = parsed.messages().get(1).quote();
        assertThat(fullDateTimeQuote).isNotNull();
        assertThat(fullDateTimeQuote.sender()).isEqualTo("A");
        assertThat(fullDateTimeQuote.date()).isEqualTo(LocalDate.of(2025, 1, 1));
        assertThat(fullDateTimeQuote.time()).isEqualTo(LocalTime.of(10, 0));
        assertThat(fullDateTimeQuote.text()).isEqualTo("旧消息");
        assertThat(parsed.messages().get(1).contentText()).isEqualTo("回复 2");
    }

    @Test
    void shouldKeepEmbeddedHeadingsAndSplitSystemEvents() throws Exception {
        ParsedChat parsed = parser.parse(Path.of("src/test/resources/fixtures/sample-chat.md"));

        ChatMessage message = parsed.messages().get(2);
        assertThat(message.seq()).isEqualTo(3);
        assertThat(message.date()).isEqualTo(LocalDate.of(2025, 5, 1));
        assertThat(message.contentText())
                .contains("看看这个：")
                .contains("## 1. 不是日期标题")
                .contains("### 小节")
                .contains("中间有空行")
                .doesNotContain("撤回了一条消息");
        assertThat(message.systemEvents()).hasSize(1);
        assertThat(message.systemEvents().get(0).time()).isEqualTo(LocalTime.of(9, 3));
        assertThat(message.systemEvents().get(0).text()).isEqualTo("\"李四\" 撤回了一条消息");
        assertThat(parsed.systemEventCount()).isEqualTo(1);
    }

    @Test
    void shouldRecognizePlaceholderOnlyAndMixedPlaceholderMessages() throws Exception {
        ParsedChat parsed = parser.parse(Path.of("src/test/resources/fixtures/sample-chat.md"));

        ChatMessage imageOnly = parsed.messages().get(3);
        assertThat(imageOnly.seq()).isEqualTo(4);
        assertThat(imageOnly.date()).isEqualTo(LocalDate.of(2025, 5, 2));
        assertThat(imageOnly.contentText()).isEqualTo("[图片]");
        assertThat(imageOnly.placeholder()).isTrue();
        assertThat(imageOnly.type()).isEqualTo(MessageType.MEDIA);

        ChatMessage mixed = parsed.messages().get(4);
        assertThat(mixed.seq()).isEqualTo(5);
        assertThat(mixed.contentText()).isEqualTo("[表情] 好的");
        assertThat(mixed.placeholder()).isFalse();
        assertThat(mixed.type()).isEqualTo(MessageType.TEXT);
    }

    @Test
    void shouldTolerateIncompleteQqRecordsAndReportCountMismatch() throws Exception {
        ParsedChat parsed = parser.parse(Path.of("src/test/resources/fixtures/qq-incomplete.md"));

        assertThat(parsed.meta().platform()).isEqualTo("qq");
        assertThat(parsed.messages()).hasSize(3);
        assertThat(parsed.warnings()).hasSize(1);
        assertThat(parsed.warnings().get(0)).contains("message_count=5");

        ChatMessage emptyMessage = parsed.messages().get(0);
        assertThat(emptyMessage.incomplete()).isTrue();
        assertThat(emptyMessage.type()).isEqualTo(MessageType.INCOMPLETE);
        assertThat(emptyMessage.date()).isNull();
        assertThat(emptyMessage.time()).isNull();
        assertThat(emptyMessage.speaker()).isNull();
        assertThat(emptyMessage.messageTime()).isNull();
        assertThat(emptyMessage.contentText()).isEqualTo("[空消息]");
        assertThat(emptyMessage.placeholder()).isTrue();

        ChatMessage quoteWithoutSpeaker = parsed.messages().get(1);
        assertThat(quoteWithoutSpeaker.incomplete()).isTrue();
        assertThat(quoteWithoutSpeaker.type()).isEqualTo(MessageType.INCOMPLETE);
        assertThat(quoteWithoutSpeaker.time()).isEqualTo(LocalTime.of(23, 35));
        assertThat(quoteWithoutSpeaker.speaker()).isNull();
        assertThat(quoteWithoutSpeaker.messageTime()).isNull();
        assertThat(quoteWithoutSpeaker.quote()).isNotNull();
        assertThat(quoteWithoutSpeaker.quote().sender()).isEqualTo("小李");
        assertThat(quoteWithoutSpeaker.quote().time()).isEqualTo(LocalTime.of(23, 30));
        assertThat(quoteWithoutSpeaker.quote().text()).isEqualTo("原话");
        assertThat(quoteWithoutSpeaker.contentText()).isEqualTo("回复内容");

        ChatMessage normal = parsed.messages().get(2);
        assertThat(normal.incomplete()).isFalse();
        assertThat(normal.type()).isEqualTo(MessageType.TEXT);
        assertThat(normal.date()).isEqualTo(LocalDate.of(2025, 6, 2));
        assertThat(normal.time()).isEqualTo(LocalTime.of(10, 1));
        assertThat(normal.speaker()).isEqualTo("小李");
        assertThat(normal.contentText()).isEqualTo("哈哈");
        assertThat(normal.systemEvents()).hasSize(1);
        assertThat(normal.systemEvents().get(0).time()).isEqualTo(LocalTime.of(10, 2));
    }
}