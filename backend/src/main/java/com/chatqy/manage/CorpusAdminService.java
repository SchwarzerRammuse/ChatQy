package com.chatqy.manage;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import com.chatqy.importer.service.ChatImportService;
import com.chatqy.importer.service.ImportResult;

/** 语料管理：上传导入、列表、导出原始文件、删除及 chat 端群友列表。 */
@Service
public class CorpusAdminService {

    private static final Logger log = LoggerFactory.getLogger(CorpusAdminService.class);

    private final ChatImportService importService;
    private final ManageRepository repository;
    private final QdrantAdminClient qdrantAdminClient;
    private final Path sourceRoot;

    public CorpusAdminService(
            ChatImportService importService,
            ManageRepository repository,
            QdrantAdminClient qdrantAdminClient,
            @Value("${chatqy.storage.source-dir:source}") String sourceDir) {
        this.importService = importService;
        this.repository = repository;
        this.qdrantAdminClient = qdrantAdminClient;
        this.sourceRoot = Path.of(sourceDir).toAbsolutePath().normalize();
    }

    public List<CorpusSummary> listCorpora() {
        return repository.listCorpora();
    }

    public List<CatalogCorpus> listReadyCatalog() {
        return repository.listCorpora().stream()
                .filter(c -> "ready".equalsIgnoreCase(c.status()))
                .map(c -> new CatalogCorpus(
                        c.id(), c.name(), c.platform(), c.chatType(), c.chunkCount()))
                .toList();
    }

    public CorpusSummary requireCorpus(long corpusId) {
        return repository.findCorpus(corpusId)
                .orElseThrow(() -> new ManageResourceNotFoundException("语料不存在: " + corpusId));
    }

    public List<SpeakerCount> listSpeakers(long corpusId, int limit) {
        requireCorpus(corpusId);
        return repository.listSpeakers(corpusId, limit);
    }

    public CorpusImportResponse uploadAndImport(MultipartFile file, long createdBy) {
        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException("上传文件不能为空");
        }
        if (createdBy <= 0) {
            throw new IllegalArgumentException("createdBy 必须大于 0");
        }
        String original = file.getOriginalFilename();
        String safeName = sanitizeFilename(original);
        String lower = safeName.toLowerCase(Locale.ROOT);
        if (!lower.endsWith(".md") && !lower.endsWith(".markdown")) {
            throw new IllegalArgumentException("只支持 .md / .markdown 文件");
        }
        try {
            Files.createDirectories(sourceRoot);
            Path target = sourceRoot.resolve(uniqueName(safeName));
            Path normalized = target.toAbsolutePath().normalize();
            if (!normalized.startsWith(sourceRoot)) {
                throw new IllegalArgumentException("非法文件名");
            }
            file.transferTo(normalized);
            try {
                ImportResult result = importService.importFile(sourceRoot, normalized, createdBy);
                CorpusSummary corpus = requireCorpus(result.corpusId());
                return new CorpusImportResponse(result, corpus);
            } catch (RuntimeException ex) {
                try {
                    Files.deleteIfExists(normalized);
                } catch (IOException cleanupEx) {
                    ex.addSuppressed(cleanupEx);
                }
                throw ex;
            }
        } catch (IOException ex) {
            throw new IllegalStateException("保存上传文件失败", ex);
        }
    }

    public ExportFile export(long corpusId) {
        CorpusSummary corpus = requireCorpus(corpusId);
        Path file = resolveInsideSourceDir(corpus.relativePath());
        if (file == null || !Files.isRegularFile(file)) {
            throw new ManageResourceNotFoundException("原始语料文件不存在: " + corpus.relativePath());
        }
        try {
            return new ExportFile(file.getFileName().toString(), Files.readAllBytes(file));
        } catch (IOException ex) {
            throw new IllegalStateException("读取原始语料文件失败", ex);
        }
    }

    public void deleteCorpus(long corpusId) {
        CorpusSummary corpus = requireCorpus(corpusId);
        if (corpus.chunkStats().indexed() > 0) {
            // 先删 Qdrant 向量点，失败时不删 MySQL，避免留下不可见的孤儿向量
            qdrantAdminClient.deleteCorpusPoints(corpusId);
        }
        repository.deleteCorpusRow(corpusId);
        Path file = resolveInsideSourceDir(corpus.relativePath());
        if (file != null) {
            try {
                boolean deleted = Files.deleteIfExists(file);
                if (!deleted) {
                    log.warn("删除语料 {} 的原始文件不存在：{}", corpusId, file);
                }
            } catch (IOException ex) {
                log.warn("删除语料 {} 的原始文件失败：{}", corpusId, ex.getMessage());
            }
        }
    }

    private Path resolveInsideSourceDir(String relativePath) {
        if (relativePath == null || relativePath.isBlank()) {
            return null;
        }
        try {
            Path candidate = sourceRoot.resolve(relativePath).toAbsolutePath().normalize();
            return candidate.startsWith(sourceRoot) ? candidate : null;
        } catch (RuntimeException ex) {
            return null;
        }
    }

    private String uniqueName(String filename) {
        if (!Files.exists(sourceRoot.resolve(filename))) {
            return filename;
        }
        int dot = filename.lastIndexOf('.');
        String base = dot > 0 ? filename.substring(0, dot) : filename;
        String ext = dot > 0 ? filename.substring(dot) : "";
        String candidate = base + "-" + System.currentTimeMillis() + ext;
        int suffix = 1;
        while (Files.exists(sourceRoot.resolve(candidate))) {
            candidate = base + "-" + System.currentTimeMillis() + "-" + suffix + ext;
            suffix++;
        }
        return candidate;
    }

    private static String sanitizeFilename(String original) {
        if (original == null || original.isBlank()) {
            return "corpus.md";
        }
        String name = original.replace('\\', '/');
        int slash = name.lastIndexOf('/');
        if (slash >= 0) {
            name = name.substring(slash + 1);
        }
        name = name.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", "_").trim();
        if (name.isEmpty() || name.equals(".") || name.equals("..")) {
            return "corpus.md";
        }
        return name.length() > 150 ? name.substring(name.length() - 150) : name;
    }
}