package com.chatqy.member;

/** chat 端可选的虚拟群友（只包含已至少映射一个语料发言人的真实群友）。 */
public record CatalogMember(
        long id,
        String name,
        int speakerCount) {
}