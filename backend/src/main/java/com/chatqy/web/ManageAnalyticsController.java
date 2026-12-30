package com.chatqy.web;

import java.util.List;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.chatqy.manage.AdminConversation;
import com.chatqy.manage.AnalyticsOverview;
import com.chatqy.manage.AnalyticsService;
import com.chatqy.manage.TokenByDay;
import com.chatqy.manage.TokenByModel;
import com.chatqy.manage.TokenByUser;
import com.chatqy.web.dto.ChatMessageResponse;

/** 管理端数据分析接口。 */
@RestController
@RequestMapping("/api/manage/analytics")
public class ManageAnalyticsController {

    private final AnalyticsService analyticsService;

    public ManageAnalyticsController(AnalyticsService analyticsService) {
        this.analyticsService = analyticsService;
    }

    @GetMapping("/overview")
    public AnalyticsOverview overview() {
        return analyticsService.overview();
    }

    @GetMapping("/tokens/by-day")
    public List<TokenByDay> tokenByDay(@RequestParam(defaultValue = "30") int limit) {
        return analyticsService.tokenByDay(limit);
    }

    @GetMapping("/tokens/by-user")
    public List<TokenByUser> tokenByUser() {
        return analyticsService.tokenByUser();
    }

    @GetMapping("/tokens/by-model")
    public List<TokenByModel> tokenByModel() {
        return analyticsService.tokenByModel();
    }

    @GetMapping("/conversations")
    public List<AdminConversation> conversations(@RequestParam(defaultValue = "100") int limit) {
        return analyticsService.listConversations(limit);
    }

    @GetMapping("/conversations/{conversationId}/messages")
    public List<ChatMessageResponse> conversationMessages(@PathVariable long conversationId) {
        return analyticsService.listConversationMessages(conversationId).stream()
                .map(ChatMessageResponse::from)
                .toList();
    }
}