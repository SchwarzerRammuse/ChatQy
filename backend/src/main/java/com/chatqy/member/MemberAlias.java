package com.chatqy.member;

/** 某个真实群友在某个语料里的一个原始发言人昵称（alias）。 */
public record MemberAlias(
        long corpusId,
        String corpusName,
        String speaker,
        long messageCount) {
}