package com.chatqy.retrieval;

/** 带人设会话的检索范围：只允许命中该群友映射的某个语料中的某个发言人切片。 */
public record SpeakerScope(long corpusId, String speaker) {

    public SpeakerScope {
        if (corpusId <= 0) {
            throw new IllegalArgumentException("corpusId 必须大于 0");
        }
        if (speaker == null || speaker.isBlank()) {
            throw new IllegalArgumentException("speaker 不能为空");
        }
        speaker = speaker.trim();
    }
}