package com.chatqy.importer.service;

/** 语料导入过程中的业务/IO 异常。 */
public class CorpusImportException extends RuntimeException {

    public CorpusImportException(String message) {
        super(message);
    }

    public CorpusImportException(String message, Throwable cause) {
        super(message, cause);
    }
}