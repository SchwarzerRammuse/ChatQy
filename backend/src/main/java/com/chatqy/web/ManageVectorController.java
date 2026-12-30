package com.chatqy.web;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.chatqy.manage.ChunkPage;
import com.chatqy.manage.ChunkStatusCounts;
import com.chatqy.manage.IndexJobStatus;
import com.chatqy.manage.VectorAdminService;
import com.chatqy.manage.VectorSettings;

/** 管理端向量管理接口。 */
@RestController
@RequestMapping("/api/manage/vector")
public class ManageVectorController {

    private final VectorAdminService vectorAdminService;

    public ManageVectorController(VectorAdminService vectorAdminService) {
        this.vectorAdminService = vectorAdminService;
    }

    @GetMapping("/corpora/{corpusId}/chunks")
    public ChunkPage chunks(
            @PathVariable long corpusId,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String keyword,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size) {
        return vectorAdminService.listChunks(corpusId, status, keyword, page, size);
    }

    @GetMapping("/corpora/{corpusId}/chunk-stats")
    public ChunkStatusCounts chunkStats(@PathVariable long corpusId) {
        return vectorAdminService.chunkStats(corpusId);
    }

    @PostMapping("/corpora/{corpusId}/index")
    public IndexJobStatus startIndexing(
            @PathVariable long corpusId,
            @RequestParam(defaultValue = "false") boolean retryFailed) {
        return vectorAdminService.startIndexing(corpusId, retryFailed);
    }

    @GetMapping("/corpora/{corpusId}/index/status")
    public IndexJobStatus indexStatus(@PathVariable long corpusId) {
        return vectorAdminService.status(corpusId);
    }

    @GetMapping("/settings")
    public VectorSettings settings() {
        return vectorAdminService.getVectorSettings();
    }

    @PutMapping("/settings")
    public VectorSettings updateSettings(@RequestBody VectorSettingsRequest request) {
        if (request == null || request.m() == null || request.efConstruct() == null || request.efSearch() == null) {
            throw new IllegalArgumentException("m、efConstruct、efSearch 都不能为空");
        }
        return vectorAdminService.updateVectorSettings(request.m(), request.efConstruct(), request.efSearch());
    }

    public record VectorSettingsRequest(Integer m, Integer efConstruct, Integer efSearch) {
    }
}