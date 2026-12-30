package com.chatqy.member;

import java.util.List;
import java.util.Optional;

import com.chatqy.retrieval.SpeakerScope;

/** 真实群友与发言人昵称映射的持久化接口。 */
public interface MemberRepository {

    List<GroupMember> listMembers();

    Optional<GroupMember> findMember(long id);

    Optional<GroupMember> findMemberByName(String name);

    long insertMember(String name);

    void updateMember(long id, String name);

    void deleteMember(long id);

    List<MemberSpeakerRow> listSpeakerRows(Long corpusId);

    List<SpeakerScope> listSpeakerScopes(long memberId);

    void upsertMapping(long corpusId, String speaker, long memberId);

    boolean deleteMapping(long corpusId, String speaker);

    boolean speakerExists(long corpusId, String speaker);

    boolean corpusExists(long corpusId);

    int countMappingsByMember(long memberId);
}