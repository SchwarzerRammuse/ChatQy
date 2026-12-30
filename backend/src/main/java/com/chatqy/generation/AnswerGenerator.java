package com.chatqy.generation;

import java.util.List;

import com.chatqy.retrieval.SpeakerScope;

import reactor.core.publisher.Flux;

/** 生成阶段统一的回答接口，便于同步回答和流式回答复用。 */
public interface AnswerGenerator {

    ChatAnswer answer(String question);

    default ChatAnswer answer(String personaSender, String question, GenerationParams params) {
        return answer(question);
    }

    /**
     * 带人设检索范围回答：speakerScopes 为 null 表示全库；非 null 时只允许命中这些 (corpus_id, speaker)。
     * 默认实现退回 3 参版本，方便旧测试替身兼容。
     */
    default ChatAnswer answer(
            String personaSender,
            List<SpeakerScope> speakerScopes,
            String question,
            GenerationParams params) {
        return answer(personaSender, question, params);
    }

    /** 带短期记忆的回答；默认实现退回不带历史的 4 参版本，方便旧测试替身兼容。 */
    default ChatAnswer answer(
            String personaSender,
            List<SpeakerScope> speakerScopes,
            String question,
            GenerationParams params,
            List<ChatHistoryMessage> history) {
        return answer(personaSender, speakerScopes, question, params);
    }

    /** 带调试开关的回答；默认实现忽略 debug，方便旧测试替身兼容。 */
    default ChatAnswer answer(
            String personaSender,
            List<SpeakerScope> speakerScopes,
            String question,
            GenerationParams params,
            List<ChatHistoryMessage> history,
            boolean debug) {
        return answer(personaSender, speakerScopes, question, params, history);
    }

    Flux<ChatStreamEvent> stream(String question);

    default Flux<ChatStreamEvent> stream(String personaSender, String question, GenerationParams params) {
        return stream(question);
    }

    default Flux<ChatStreamEvent> stream(
            String personaSender,
            List<SpeakerScope> speakerScopes,
            String question,
            GenerationParams params) {
        return stream(personaSender, question, params);
    }

    default Flux<ChatStreamEvent> stream(
            String personaSender,
            List<SpeakerScope> speakerScopes,
            String question,
            GenerationParams params,
            List<ChatHistoryMessage> history) {
        return stream(personaSender, speakerScopes, question, params);
    }

    /** 带调试开关的流式回答；默认实现忽略 debug，方便旧测试替身兼容。 */
    default Flux<ChatStreamEvent> stream(
            String personaSender,
            List<SpeakerScope> speakerScopes,
            String question,
            GenerationParams params,
            List<ChatHistoryMessage> history,
            boolean debug) {
        return stream(personaSender, speakerScopes, question, params, history);
    }
}