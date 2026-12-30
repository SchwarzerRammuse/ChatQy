package com.chatqy.member;

/** 语料中的一条发言人昵称及其当前映射到的真实群友（未映射时 memberId/memberName 为空）。 */
public record MemberSpeakerRow(
        long corpusId,
        String corpusName,
        String speaker,
        long messageCount,
        Long memberId,
        String memberName) {
}