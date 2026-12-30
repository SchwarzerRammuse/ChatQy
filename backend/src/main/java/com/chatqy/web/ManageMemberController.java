package com.chatqy.web;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.chatqy.member.MemberService;
import com.chatqy.member.MemberSpeakerRow;
import com.chatqy.member.MemberSummary;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

/** 管理端群友管理接口：真实群友 CRUD + 语料发言人昵称映射。 */
@RestController
@RequestMapping("/api/manage/members")
public class ManageMemberController {

    private final MemberService memberService;

    public ManageMemberController(MemberService memberService) {
        this.memberService = memberService;
    }

    @GetMapping
    public List<MemberSummary> list() {
        return memberService.listSummaries();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public MemberSummary create(@Valid @RequestBody MemberNameRequest request) {
        return memberService.createMember(request.name());
    }

    @PutMapping("/{memberId}")
    public MemberSummary rename(
            @PathVariable long memberId,
            @Valid @RequestBody MemberNameRequest request) {
        return memberService.renameMember(memberId, request.name());
    }

    @DeleteMapping("/{memberId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable long memberId) {
        memberService.deleteMember(memberId);
    }

    @GetMapping("/speakers")
    public List<MemberSpeakerRow> speakers(@RequestParam(required = false) Long corpusId) {
        return memberService.listSpeakerRows(corpusId);
    }

    @PutMapping("/mappings")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void mapSpeaker(@Valid @RequestBody MappingRequest request) {
        memberService.mapSpeaker(request.corpusId(), request.speaker(), request.memberId());
    }

    @DeleteMapping("/mappings")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void unmapSpeaker(@RequestParam long corpusId, @RequestParam String speaker) {
        memberService.unmapSpeaker(corpusId, speaker);
    }

    public record MemberNameRequest(
            @NotBlank @Size(max = 64) String name) {
    }

    public record MappingRequest(
            @Positive long corpusId,
            @NotBlank @Size(max = 128) String speaker,
            @Positive long memberId) {
    }
}