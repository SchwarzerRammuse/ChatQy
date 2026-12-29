package com.chatqy.retrieval;

/** 向量召回失败。 */
public class RetrievalException extends RuntimeException {

    public RetrievalException(String message, Throwable cause) {
        super(message, cause);
    }

    public RetrievalException(String message) {
        super(message);
    }
}
