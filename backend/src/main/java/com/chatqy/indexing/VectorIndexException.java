package com.chatqy.indexing;

/** 向量化写入 Qdrant 失败。 */
public class VectorIndexException extends RuntimeException {

    public VectorIndexException(String message, Throwable cause) {
        super(message, cause);
    }
}