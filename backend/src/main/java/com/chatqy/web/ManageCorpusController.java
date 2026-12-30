package com.chatqy.web;

import java.nio.charset.StandardCharsets;
import java.util.List;

import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import com.chatqy.auth.CurrentUser;
import com.chatqy.manage.CorpusAdminService;
import com.chatqy.manage.CorpusImportResponse;
import com.chatqy.manage.CorpusSummary;
import com.chatqy.manage.ExportFile;

/** 管理端语料管理接口。 */
@RestController
@RequestMapping("/api/manage/corpora")
public class ManageCorpusController {

    private final CorpusAdminService corpusAdminService;

    public ManageCorpusController(CorpusAdminService corpusAdminService) {
        this.corpusAdminService = corpusAdminService;
    }

    @GetMapping
    public List<CorpusSummary> list() {
        return corpusAdminService.listCorpora();
    }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public CorpusImportResponse upload(
            @RequestAttribute(CurrentUser.REQUEST_ATTRIBUTE) CurrentUser currentUser,
            @RequestParam("file") MultipartFile file) {
        return corpusAdminService.uploadAndImport(file, currentUser.id());
    }

    @GetMapping("/{corpusId}/export")
    public ResponseEntity<byte[]> export(@PathVariable long corpusId) {
        ExportFile file = corpusAdminService.export(corpusId);
        HttpHeaders headers = new HttpHeaders();
        headers.setContentDisposition(ContentDisposition.attachment()
                .filename(file.filename(), StandardCharsets.UTF_8)
                .build());
        return ResponseEntity.ok()
                .headers(headers)
                .contentType(new MediaType("text", "markdown", StandardCharsets.UTF_8))
                .body(file.content());
    }

    @DeleteMapping("/{corpusId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable long corpusId) {
        corpusAdminService.deleteCorpus(corpusId);
    }
}