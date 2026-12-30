package com.chatqy.member;

import java.util.List;
import java.util.Optional;

import com.chatqy.retrieval.SpeakerScope;

/** 会话创建时校验群友是否存在且已配置至少一个语料发言人映射，并为带人设会话解析检索范围。 */
@FunctionalInterface
public interface MemberLookup {

    Optional<GroupMember> findSelectableMember(long memberId);

    /** 默认返回空列表，便于测试里用 lambda 实现；MemberService 会覆盖为真实映射。 */
    default List<SpeakerScope> findSpeakerScopes(long memberId) {
        return List.of();
    }
}