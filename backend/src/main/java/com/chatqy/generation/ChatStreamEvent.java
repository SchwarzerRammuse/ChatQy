package com.chatqy.generation;

import java.util.Objects;

/** 流式回答事件：先推送文本增量，最后推送完整 ChatAnswer。 */
public sealed interface ChatStreamEvent permits ChatStreamEvent.Delta, ChatStreamEvent.Done {

    record Delta(String text) implements ChatStreamEvent {
        public Delta {
            text = text == null ? "" : text;
        }
    }

    record Done(ChatAnswer answer) implements ChatStreamEvent {
        public Done {
            Objects.requireNonNull(answer, "answer 不能为空");
        }
    }
}