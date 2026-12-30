package com.chatqy.member;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.Test;

import com.chatqy.manage.ManageResourceNotFoundException;
import com.chatqy.retrieval.SpeakerScope;

class MemberServiceTest {

    @Test
    void shouldCreateRenameAndDeleteMembersWithValidation() {
        FakeMemberRepository repository = new FakeMemberRepository();
        MemberService service = new MemberService(repository);

        MemberSummary created = service.createMember("  张三  ");
        assertThat(created.name()).isEqualTo("张三");
        assertThat(created.speakerCount()).isZero();
        assertThat(created.aliases()).isEmpty();

        assertThatThrownBy(() -> service.createMember("张三"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("已存在");
        assertThatThrownBy(() -> service.createMember("   "))
                .isInstanceOf(IllegalArgumentException.class);

        MemberSummary renamed = service.renameMember(created.id(), "张三丰");
        assertThat(renamed.name()).isEqualTo("张三丰");

        MemberSummary other = service.createMember("李四");
        assertThatThrownBy(() -> service.renameMember(other.id(), "张三丰"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("已存在");
        assertThatThrownBy(() -> service.renameMember(999L, "王五"))
                .isInstanceOf(ManageResourceNotFoundException.class);

        service.deleteMember(other.id());
        assertThat(service.listSummaries()).extracting(MemberSummary::name).containsExactly("张三丰");
        assertThatThrownBy(() -> service.deleteMember(other.id()))
                .isInstanceOf(ManageResourceNotFoundException.class);
    }

    @Test
    void shouldMapSpeakersBuildSummariesAndCatalogOnlyMappedMembers() {
        FakeMemberRepository repository = new FakeMemberRepository();
        repository.corpora.add(1L);
        repository.corpora.add(2L);
        repository.speakers.add(new SpeakerKey(1L, "老张"));
        repository.speakers.add(new SpeakerKey(1L, "张哥"));
        repository.speakers.add(new SpeakerKey(2L, "老张"));
        repository.speakers.add(new SpeakerKey(1L, "路人"));
        MemberService service = new MemberService(repository);

        MemberSummary zhang = service.createMember("张三");
        MemberSummary li = service.createMember("李四");
        Long liId = li.id();

        service.mapSpeaker(1L, "老张", zhang.id());
        service.mapSpeaker(1L, "张哥", zhang.id());
        service.mapSpeaker(2L, "老张", zhang.id());
        service.mapSpeaker(1L, "老张", zhang.id());

        List<MemberSummary> summaries = service.listSummaries();
        MemberSummary zhangSummary = summaries.stream()
                .filter(s -> s.id() == zhang.id()).findFirst().orElseThrow();
        assertThat(zhangSummary.speakerCount()).isEqualTo(3);
        assertThat(zhangSummary.aliases()).extracting(MemberAlias::speaker)
                .containsExactlyInAnyOrder("老张", "张哥", "老张");
        assertThat(summaries.stream().filter(s -> s.id() == liId).findFirst().orElseThrow()
                .speakerCount()).isZero();

        List<CatalogMember> catalog = service.listCatalogMembers();
        assertThat(catalog).containsExactly(new CatalogMember(zhang.id(), "张三", 3));
        assertThat(service.findSelectableMember(zhang.id())).isPresent();
        assertThat(service.findSelectableMember(liId)).isEmpty();
        assertThat(service.findSelectableMember(999L)).isEmpty();
        assertThat(service.findSpeakerScopes(zhang.id())).containsExactlyInAnyOrder(
                new SpeakerScope(1L, "老张"),
                new SpeakerScope(1L, "张哥"),
                new SpeakerScope(2L, "老张"));
        assertThat(service.findSpeakerScopes(liId)).isEmpty();

        List<MemberSpeakerRow> rows = service.listSpeakerRows(1L);
        assertThat(rows).hasSize(3);
        assertThat(rows.stream().filter(r -> r.speaker().equals("老张")).findFirst().orElseThrow()
                .memberName()).isEqualTo("张三");
        assertThat(rows.stream().filter(r -> r.speaker().equals("路人")).findFirst().orElseThrow()
                .memberId()).isNull();

        assertThatThrownBy(() -> service.mapSpeaker(1L, "不存在的人", zhang.id()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("不存在发言人");
        assertThatThrownBy(() -> service.mapSpeaker(1L, "老张", 999L))
                .isInstanceOf(ManageResourceNotFoundException.class);
        assertThatThrownBy(() -> service.mapSpeaker(999L, "老张", zhang.id()))
                .isInstanceOf(ManageResourceNotFoundException.class);

        service.unmapSpeaker(1L, "张哥");
        assertThat(service.listSummaries().stream()
                .filter(s -> s.id() == zhang.id()).findFirst().orElseThrow()
                .speakerCount()).isEqualTo(2);
        assertThatThrownBy(() -> service.unmapSpeaker(1L, "张哥"))
                .isInstanceOf(ManageResourceNotFoundException.class);
    }

    private record SpeakerKey(long corpusId, String speaker) {
    }

    private static class FakeMemberRepository implements MemberRepository {

        private final Map<Long, GroupMember> members = new LinkedHashMap<>();
        private final java.util.Set<Long> corpora = new java.util.HashSet<>();
        private final java.util.Set<SpeakerKey> speakers = new java.util.HashSet<>();
        private final Map<SpeakerKey, Long> mappings = new LinkedHashMap<>();
        private long seq;

        @Override
        public List<GroupMember> listMembers() {
            return List.copyOf(members.values());
        }

        @Override
        public Optional<GroupMember> findMember(long id) {
            return Optional.ofNullable(members.get(id));
        }

        @Override
        public Optional<GroupMember> findMemberByName(String name) {
            return members.values().stream().filter(m -> m.name().equals(name)).findFirst();
        }

        @Override
        public long insertMember(String name) {
            long id = ++seq;
            LocalDateTime now = LocalDateTime.of(2025, 1, 1, 0, 0);
            members.put(id, new GroupMember(id, name, now, now));
            return id;
        }

        @Override
        public void updateMember(long id, String name) {
            GroupMember old = members.get(id);
            members.put(id, new GroupMember(id, name, old.createdAt(), LocalDateTime.of(2025, 1, 2, 0, 0)));
        }

        @Override
        public void deleteMember(long id) {
            members.remove(id);
            mappings.values().removeIf(memberId -> memberId == id);
        }

        @Override
        public List<MemberSpeakerRow> listSpeakerRows(Long corpusId) {
            List<MemberSpeakerRow> rows = new ArrayList<>();
            for (SpeakerKey key : speakers) {
                if (corpusId != null && key.corpusId() != corpusId) {
                    continue;
                }
                Long memberId = mappings.get(key);
                String memberName = memberId == null ? null : members.get(memberId).name();
                rows.add(new MemberSpeakerRow(
                        key.corpusId(),
                        "语料" + key.corpusId(),
                        key.speaker(),
                        10L,
                        memberId,
                        memberName));
            }
            return rows;
        }

        @Override
        public List<SpeakerScope> listSpeakerScopes(long memberId) {
            return mappings.entrySet().stream()
                    .filter(entry -> entry.getValue() == memberId)
                    .map(entry -> new SpeakerScope(entry.getKey().corpusId(), entry.getKey().speaker()))
                    .sorted(java.util.Comparator.comparingLong(SpeakerScope::corpusId)
                            .thenComparing(SpeakerScope::speaker))
                    .toList();
        }

        @Override
        public void upsertMapping(long corpusId, String speaker, long memberId) {
            mappings.put(new SpeakerKey(corpusId, speaker), memberId);
        }

        @Override
        public boolean deleteMapping(long corpusId, String speaker) {
            return mappings.remove(new SpeakerKey(corpusId, speaker)) != null;
        }

        @Override
        public boolean speakerExists(long corpusId, String speaker) {
            return speakers.contains(new SpeakerKey(corpusId, speaker));
        }

        @Override
        public boolean corpusExists(long corpusId) {
            return corpora.contains(corpusId);
        }

        @Override
        public int countMappingsByMember(long memberId) {
            return (int) mappings.values().stream().filter(id -> id == memberId).count();
        }
    }
}