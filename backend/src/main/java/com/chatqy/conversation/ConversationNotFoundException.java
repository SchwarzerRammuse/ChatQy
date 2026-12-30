package com.chatqy.conversation;

/** 会话不存在。 */
public class ConversationNotFoundException extends RuntimeException {

    public ConversationNotFoundException(String message) {
        super(message);
    }
}