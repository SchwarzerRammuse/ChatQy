package com.chatqy.web;

import java.util.List;
import java.util.Map;

import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.chatqy.runtime.RuntimeConfigEntry;
import com.chatqy.runtime.RuntimeConfigService;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;

/** 管理端运行参数（global / conversation 覆盖）接口。 */
@RestController
@RequestMapping("/api/manage/configs")
public class ManageConfigController {

    private final RuntimeConfigService runtimeConfigService;

    public ManageConfigController(RuntimeConfigService runtimeConfigService) {
        this.runtimeConfigService = runtimeConfigService;
    }

    @GetMapping
    public ConfigOverview overview() {
        List<RuntimeConfigEntry> overrides = runtimeConfigService.listAll().stream()
                .filter(entry -> RuntimeConfigService.SCOPE_CONVERSATION.equals(entry.scope()))
                .toList();
        return new ConfigOverview(
                runtimeConfigService.definitions(),
                runtimeConfigService.listGlobal(),
                overrides);
    }

    @PutMapping("/global")
    public ConfigOverview updateGlobal(@Valid @RequestBody ConfigValuesRequest request) {
        runtimeConfigService.upsertGlobal(request.values());
        return overview();
    }

    @PutMapping("/conversations/{conversationId}")
    public ConfigOverview updateConversation(
            @PathVariable long conversationId,
            @Valid @RequestBody ConfigValuesRequest request) {
        runtimeConfigService.upsertConversation(conversationId, request.values());
        return overview();
    }

    @DeleteMapping("/conversations/{conversationId}")
    public ConfigOverview deleteConversationOverride(
            @PathVariable long conversationId,
            @RequestParam String key) {
        runtimeConfigService.deleteConversationOverride(conversationId, key);
        return overview();
    }

    public record ConfigValuesRequest(@NotNull Map<String, String> values) {
    }

    public record ConfigOverview(
            List<RuntimeConfigService.Definition> definitions,
            List<RuntimeConfigEntry> global,
            List<RuntimeConfigEntry> conversationOverrides) {
    }
}