package com.chatqy.generation;

import reactor.core.publisher.Flux;

/** 生成阶段统一的回答接口，便于同步回答和流式回答复用。 */
public interface AnswerGenerator {

    ChatAnswer answer(long corpusId, String question);

    Flux<ChatStreamEvent> stream(long corpusId, String question);
}