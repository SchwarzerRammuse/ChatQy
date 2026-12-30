package com.chatqy.member;

import java.time.LocalDateTime;
import java.util.List;

/** 管理端群友视图：真实群友 + 其映射的全部原始发言人昵称。 */
public record MemberSummary(
        long id,
        String name,
        int speakerCount,
        long messageCount,
        List<MemberAlias> aliases,
        LocalDateTime createdAt,
        LocalDateTime updatedAt) {
}