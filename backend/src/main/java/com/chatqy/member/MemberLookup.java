package com.chatqy.member;

import java.util.Optional;

/** 会话创建时校验群友是否存在且已配置至少一个语料发言人映射。 */
@FunctionalInterface
public interface MemberLookup {

    Optional<GroupMember> findSelectableMember(long memberId);
}