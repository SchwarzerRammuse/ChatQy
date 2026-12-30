package com.chatqy.web;

import java.util.List;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.chatqy.manage.CatalogCorpus;
import com.chatqy.manage.CorpusAdminService;
import com.chatqy.manage.SpeakerCount;

/** chat 端语料/群友目录接口。 */
@RestController
@RequestMapping("/api/corpora")
public class CatalogController {

    private final CorpusAdminService corpusAdminService;

    public CatalogController(CorpusAdminService corpusAdminService) {
        this.corpusAdminService = corpusAdminService;
    }

    @GetMapping
    public List<CatalogCorpus> list() {
        return corpusAdminService.listReadyCatalog();
    }

    @GetMapping("/{corpusId}/speakers")
    public List<SpeakerCount> speakers(@PathVariable long corpusId) {
        return corpusAdminService.listSpeakers(corpusId, 500);
    }
}