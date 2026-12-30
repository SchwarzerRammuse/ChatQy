package com.chatqy.member;

import java.time.LocalDateTime;

/** 真实群友（chat 端可选的虚拟群友人设）。 */
public record GroupMember(
        long id,
        String name,
        LocalDateTime createdAt,
        LocalDateTime updatedAt) {
}