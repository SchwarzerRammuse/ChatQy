package com.chatqy.member;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

import com.chatqy.manage.ManageResourceNotFoundException;
import com.chatqy.retrieval.SpeakerScope;

/** 真实群友（模拟人设）与语料发言人昵称映射的业务逻辑。 */
@Service
public class MemberService implements MemberLookup {

    private static final int MAX_NAME_LENGTH = 64;

    private final MemberRepository repository;

    public MemberService(MemberRepository repository) {
        this.repository = Objects.requireNonNull(repository, "repository 不能为空");
    }

    public List<MemberSummary> listSummaries() {
        List<GroupMember> members = repository.listMembers();
        List<MemberSpeakerRow> rows = repository.listSpeakerRows(null);
        Map<Long, List<MemberAlias>> aliasesByMember = new LinkedHashMap<>();
        for (MemberSpeakerRow row : rows) {
            if (row.memberId() == null) {
                continue;
            }
            aliasesByMember.computeIfAbsent(row.memberId(), key -> new ArrayList<>())
                    .add(new MemberAlias(
                            row.corpusId(),
                            row.corpusName(),
                            row.speaker(),
                            row.messageCount()));
        }
        List<MemberSummary> summaries = new ArrayList<>(members.size());
        for (GroupMember member : members) {
            List<MemberAlias> aliases = List.copyOf(
                    aliasesByMember.getOrDefault(member.id(), List.of()));
            long messageCount = aliases.stream().mapToLong(MemberAlias::messageCount).sum();
            summaries.add(new MemberSummary(
                    member.id(),
                    member.name(),
                    aliases.size(),
                    messageCount,
                    aliases,
                    member.createdAt(),
                    member.updatedAt()));
        }
        return summaries;
    }

    /** chat 端目录：只有至少配置了一条映射的群友才可选作人设。 */
    public List<CatalogMember> listCatalogMembers() {
        return listSummaries().stream()
                .filter(summary -> summary.speakerCount() > 0)
                .map(summary -> new CatalogMember(
                        summary.id(), summary.name(), summary.speakerCount()))
                .toList();
    }

    public List<MemberSpeakerRow> listSpeakerRows(Long corpusId) {
        if (corpusId != null && corpusId <= 0) {
            throw new IllegalArgumentException("corpusId 必须大于 0");
        }
        return repository.listSpeakerRows(corpusId);
    }

    public MemberSummary createMember(String rawName) {
        String name = validateName(rawName);
        if (repository.findMemberByName(name).isPresent()) {
            throw new IllegalArgumentException("群友名称已存在: " + name);
        }
        long id;
        try {
            id = repository.insertMember(name);
        } catch (DataIntegrityViolationException ex) {
            throw new IllegalArgumentException("群友名称已存在: " + name);
        }
        return loadSummary(id);
    }

    public MemberSummary renameMember(long memberId, String rawName) {
        if (memberId <= 0) {
            throw new IllegalArgumentException("memberId 必须大于 0");
        }
        String name = validateName(rawName);
        requireMember(memberId);
        Optional<GroupMember> sameName = repository.findMemberByName(name);
        if (sameName.isPresent() && sameName.get().id() != memberId) {
            throw new IllegalArgumentException("群友名称已存在: " + name);
        }
        try {
            repository.updateMember(memberId, name);
        } catch (DataIntegrityViolationException ex) {
            throw new IllegalArgumentException("群友名称已存在: " + name);
        }
        return loadSummary(memberId);
    }

    public void deleteMember(long memberId) {
        if (memberId <= 0) {
            throw new IllegalArgumentException("memberId 必须大于 0");
        }
        requireMember(memberId);
        repository.deleteMember(memberId);
    }

    public MemberSpeakerRow mapSpeaker(long corpusId, String rawSpeaker, long memberId) {
        if (corpusId <= 0) {
            throw new IllegalArgumentException("corpusId 必须大于 0");
        }
        if (memberId <= 0) {
            throw new IllegalArgumentException("memberId 必须大于 0");
        }
        String speaker = validateSpeaker(rawSpeaker);
        if (!repository.corpusExists(corpusId)) {
            throw new ManageResourceNotFoundException("语料不存在: " + corpusId);
        }
        requireMember(memberId);
        if (!repository.speakerExists(corpusId, speaker)) {
            throw new IllegalArgumentException("语料 #" + corpusId + " 中不存在发言人: " + speaker);
        }
        repository.upsertMapping(corpusId, speaker, memberId);
        return repository.listSpeakerRows(corpusId).stream()
                .filter(row -> row.speaker().equals(speaker))
                .findFirst()
                .orElseGet(() -> new MemberSpeakerRow(
                        corpusId,
                        null,
                        speaker,
                        0L,
                        memberId,
                        repository.findMember(memberId).map(GroupMember::name).orElse(null)));
    }

    public void unmapSpeaker(long corpusId, String rawSpeaker) {
        if (corpusId <= 0) {
            throw new IllegalArgumentException("corpusId 必须大于 0");
        }
        String speaker = validateSpeaker(rawSpeaker);
        if (!repository.deleteMapping(corpusId, speaker)) {
            throw new ManageResourceNotFoundException(
                    "映射不存在: corpusId=" + corpusId + ", speaker=" + speaker);
        }
    }

    @Override
    public Optional<GroupMember> findSelectableMember(long memberId) {
        if (memberId <= 0) {
            return Optional.empty();
        }
        if (repository.countMappingsByMember(memberId) <= 0) {
            return Optional.empty();
        }
        return repository.findMember(memberId);
    }

    @Override
    public List<SpeakerScope> findSpeakerScopes(long memberId) {
        if (memberId <= 0) {
            return List.of();
        }
        return repository.listSpeakerScopes(memberId);
    }

    private MemberSummary loadSummary(long memberId) {
        return listSummaries().stream()
                .filter(summary -> summary.id() == memberId)
                .findFirst()
                .orElseThrow(() -> new ManageResourceNotFoundException("群友不存在: " + memberId));
    }

    private GroupMember requireMember(long memberId) {
        return repository.findMember(memberId)
                .orElseThrow(() -> new ManageResourceNotFoundException("群友不存在: " + memberId));
    }

    private static String validateName(String rawName) {
        if (rawName == null || rawName.isBlank()) {
            throw new IllegalArgumentException("群友名称不能为空");
        }
        String name = rawName.trim();
        if (name.length() > MAX_NAME_LENGTH) {
            throw new IllegalArgumentException("群友名称不能超过 " + MAX_NAME_LENGTH + " 个字符");
        }
        return name;
    }

    private static String validateSpeaker(String rawSpeaker) {
        if (rawSpeaker == null || rawSpeaker.isBlank()) {
            throw new IllegalArgumentException("speaker 不能为空");
        }
        String speaker = rawSpeaker.trim();
        if (speaker.length() > 128) {
            throw new IllegalArgumentException("speaker 不能超过 128 个字符");
        }
        return speaker;
    }
}