package com.chatqy.generation;

/** 调用大模型生成回答失败。 */
public class ChatGenerationException extends RuntimeException {

    public ChatGenerationException(String message, Throwable cause) {
        super(message, cause);
    }

    public ChatGenerationException(String message) {
        super(message);
    }
}