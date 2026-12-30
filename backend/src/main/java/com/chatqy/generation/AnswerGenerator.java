package com.chatqy.generation;

import reactor.core.publisher.Flux;

/** 生成阶段统一的回答接口，便于同步回答和流式回答复用。 */
public interface AnswerGenerator {

    ChatAnswer answer(String question);

    default ChatAnswer answer(String personaSender, String question, GenerationParams params) {
        return answer(question);
    }

    Flux<ChatStreamEvent> stream(String question);

    default Flux<ChatStreamEvent> stream(String personaSender, String question, GenerationParams params) {
        return stream(question);
    }
}