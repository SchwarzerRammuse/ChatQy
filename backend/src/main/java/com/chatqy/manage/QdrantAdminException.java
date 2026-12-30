package com.chatqy.manage;

/** Qdrant 管理操作（删除点、更新 HNSW 配置）失败。 */
public class QdrantAdminException extends RuntimeException {

    public QdrantAdminException(String message, Throwable cause) {
        super(message, cause);
    }
}