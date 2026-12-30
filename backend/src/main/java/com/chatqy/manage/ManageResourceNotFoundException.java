package com.chatqy.manage;

/** 管理端资源不存在。 */
public class ManageResourceNotFoundException extends RuntimeException {

    public ManageResourceNotFoundException(String message) {
        super(message);
    }
}