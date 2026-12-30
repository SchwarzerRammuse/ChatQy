package com.chatqy.web;

import java.util.List;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.chatqy.member.CatalogMember;
import com.chatqy.member.MemberService;

/** chat 端可选的虚拟群友目录（仅包含已配置至少一条语料发言人映射的群友）。 */
@RestController
@RequestMapping("/api/members")
public class MemberCatalogController {

    private final MemberService memberService;

    public MemberCatalogController(MemberService memberService) {
        this.memberService = memberService;
    }

    @GetMapping
    public List<CatalogMember> list() {
        return memberService.listCatalogMembers();
    }
}