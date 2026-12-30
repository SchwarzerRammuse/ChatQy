package com.chatqy.manage;

/** 语料中的群友及其消息数。 */
public record SpeakerCount(String sender, long messageCount) {
}