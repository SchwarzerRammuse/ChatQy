package com.chatqy.importer.service;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.chatqy.importer.chunk.ChatChunk;
import com.chatqy.importer.chunk.ChatChunker;
import com.chatqy.importer.markdown.ChatExportMeta;
import com.chatqy.importer.markdown.ChatMessage;
import com.chatqy.importer.markdown.MarkdownChatParser;
import com.chatqy.importer.markdown.MessageType;
import com.chatqy.importer.markdown.ParsedChat;
import com.chatqy.importer.markdown.QuoteBlock;
import com.chatqy.importer.repository.ChunkRecord;
import com.chatqy.importer.repository.CorpusFileRecord;
import com.chatqy.importer.repository.CorpusMessageRecord;
import com.chatqy.importer.repository.CorpusRepository;

/**
 * 导入编排：Markdown 文件 -> 解析 -> 切片 -> 写入 MySQL。
 *
 * <p>整个导入过程在一个事务里：corpus_file、corpus_message、chunk 任意一步失败都会整体回滚，
 * 不会留下“有文件记录但没有切片”的半成品。Qdrant 向量化不在这里做，留给后续阶段。</p>
 */
@Service
public class ChatImportService {

    private static final int MAX_NAME_LENGTH = 128;
    private static final int MAX_PLATFORM_LENGTH = 16;
    private static final int MAX_CHAT_TYPE_LENGTH = 16;
    private static final int MAX_EXTERNAL_ID_LENGTH = 128;
    private static final int MAX_SENDER_LENGTH = 128;

    private final MarkdownChatParser parser;
    private final ChatChunker chunker;
    private final CorpusRepository repository;

    public ChatImportService(MarkdownChatParser parser, ChatChunker chunker, CorpusRepository repository) {
        this.parser = parser;
        this.chunker = chunker;
        this.repository = repository;
    }

    @Transactional(rollbackFor = Exception.class)
    public ImportResult importFile(Path sourceRoot, Path markdownFile) {
        return importFile(sourceRoot, markdownFile, null);
    }

    @Transactional(rollbackFor = Exception.class)
    public ImportResult importFile(Path sourceRoot, Path markdownFile, Long createdBy) {
        if (sourceRoot == null || markdownFile == null) {
            throw new IllegalArgumentException("sourceRoot 和 markdownFile 不能为空");
        }
        Path root = sourceRoot.toAbsolutePath().normalize();
        Path file = markdownFile.toAbsolutePath().normalize();
        if (!Files.isRegularFile(file)) {
            throw new IllegalArgumentException("语料文件不存在: " + file);
        }
        if (!file.startsWith(root)) {
            throw new IllegalArgumentException("语料文件必须位于 source 目录内: " + root);
        }

        byte[] bytes;
        try {
            bytes = Files.readAllBytes(file);
        } catch (IOException ex) {
            throw new CorpusImportException("读取语料文件失败: " + file, ex);
        }

        ParsedChat parsed = parser.parse(new String(bytes, StandardCharsets.UTF_8));
        List<ChatChunk> chunks = chunker.chunk(parsed.messages());

        String fileHash = sha256Hex(bytes);
        String relativePath = root.relativize(file).toString().replace('\\', '/').replace(File.separatorChar, '/');
        ChatExportMeta meta = parsed.meta();

        CorpusFileRecord fileRecord = new CorpusFileRecord(
                buildCorpusName(meta, file),
                normalizePlatform(meta.platform()),
                normalizeChatType(meta.chatType()),
                truncate(meta.conversationId(), MAX_EXTERNAL_ID_LENGTH),
                relativePath,
                fileHash,
                bytes.length,
                parseExportedAt(meta.exportedAt()),
                meta.declaredMessageCount() == null ? 0 : meta.declaredMessageCount(),
                parsed.messages().size(),
                chunks.size(),
                null,
                "importing",
                createdBy);

        long corpusId = repository.insertCorpusFile(fileRecord);
        List<CorpusMessageRecord> messageRecords = buildMessageRecords(parsed.messages());
        repository.insertMessages(corpusId, messageRecords);

        Map<Integer, Long> seqToId = repository.findMessageIdsBySeq(corpusId);
        List<ChunkRecord> chunkRecords = buildChunkRecords(chunks, seqToId);
        repository.insertChunks(corpusId, chunkRecords);
        repository.updateCorpusStatus(corpusId, "ready", chunks.size(), null);

        return new ImportResult(
                corpusId,
                relativePath,
                fileHash,
                parsed.messages().size(),
                chunks.size(),
                parsed.warnings());
    }

    private List<CorpusMessageRecord> buildMessageRecords(List<ChatMessage> messages) {
        List<CorpusMessageRecord> records = new ArrayList<>(messages.size());
        for (ChatMessage message : messages) {
            QuoteBlock quote = message.quote();
            records.add(new CorpusMessageRecord(
                    message.seq(),
                    message.messageTime(),
                    truncate(message.speaker(), MAX_SENDER_LENGTH),
                    message.contentRaw(),
                    message.contentText(),
                    msgType(message.type()),
                    message.placeholder(),
                    quote == null ? null : quote.sender(),
                    quote == null ? null : quote.time(),
                    quote == null ? null : quote.text(),
                    messageHash(message)));
        }
        return records;
    }

    private List<ChunkRecord> buildChunkRecords(List<ChatChunk> chunks, Map<Integer, Long> seqToId) {
        List<ChunkRecord> records = new ArrayList<>(chunks.size());
        for (ChatChunk chunk : chunks) {
            List<Long> messageIds = new ArrayList<>(chunk.messageSeqs().size());
            for (Integer seq : chunk.messageSeqs()) {
                Long messageId = seqToId.get(seq);
                if (messageId == null) {
                    throw new CorpusImportException(
                            "切片 " + chunk.index() + " 引用了未入库的消息 seq=" + seq);
                }
                messageIds.add(messageId);
            }
            records.add(new ChunkRecord(
                    chunk.index(),
                    chunk.text(),
                    chunk.tokenCount(),
                    chunk.startTime(),
                    chunk.endTime(),
                    chunk.speakers(),
                    messageIds,
                    chunk.contentHash(),
                    "pending"));
        }
        return records;
    }

    private static String buildCorpusName(ChatExportMeta meta, Path file) {
        String name = firstNonBlank(meta.conversation(), meta.title(), stripExtension(file.getFileName().toString()));
        return truncate(name, MAX_NAME_LENGTH);
    }

    private static String normalizePlatform(String raw) {
        if (raw == null || raw.isBlank()) {
            return "unknown";
        }
        String value = raw.trim().toLowerCase(Locale.ROOT);
        return truncate(value, MAX_PLATFORM_LENGTH);
    }

    private static String normalizeChatType(String raw) {
        if (raw == null || raw.isBlank()) {
            return "unknown";
        }
        String value = raw.trim().toLowerCase(Locale.ROOT);
        String mapped = switch (value) {
            case "群聊", "group", "groupchat", "group_chat" -> "group";
            case "私聊", "private", "single", "c2c" -> "private";
            default -> value;
        };
        return truncate(mapped, MAX_CHAT_TYPE_LENGTH);
    }

    private static String msgType(MessageType type) {
        return type == null ? "unknown" : type.name().toLowerCase(Locale.ROOT);
    }

    private static LocalDateTime parseExportedAt(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String value = raw.trim();
        try {
            return OffsetDateTime.parse(value).toLocalDateTime();
        } catch (DateTimeParseException ignored) {
            // 继续尝试无时区格式
        }
        try {
            return LocalDateTime.parse(value);
        } catch (DateTimeParseException ignored) {
            return null;
        }
    }

    private static String messageHash(ChatMessage message) {
        QuoteBlock quote = message.quote();
        String fingerprint = String.join("\u001f",
                String.valueOf(message.seq()),
                String.valueOf(message.lineNumber()),
                String.valueOf(message.messageTime()),
                nullToEmpty(message.speaker()),
                nullToEmpty(message.contentRaw()),
                String.valueOf(message.type()),
                String.valueOf(message.placeholder()),
                String.valueOf(message.incomplete()),
                quote == null ? "" : nullToEmpty(quote.sender()),
                quote == null || quote.date() == null ? "" : quote.date().toString(),
                quote == null || quote.time() == null ? "" : quote.time().toString(),
                quote == null ? "" : nullToEmpty(quote.text()));
        return sha1Hex(fingerprint);
    }

    private static String sha256Hex(byte[] bytes) {
        return hex(digest("SHA-256", bytes));
    }

    private static String sha1Hex(String text) {
        return hex(digest("SHA-1", text.getBytes(StandardCharsets.UTF_8)));
    }

    private static byte[] digest(String algorithm, byte[] bytes) {
        try {
            return MessageDigest.getInstance(algorithm).digest(bytes);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(algorithm + " 不可用", ex);
        }
    }

    private static String hex(byte[] bytes) {
        return HexFormat.of().formatHex(bytes);
    }

    private static String firstNonBlank(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value.trim();
            }
        }
        return "未命名语料";
    }

    private static String stripExtension(String filename) {
        int dot = filename.lastIndexOf('.');
        return dot > 0 ? filename.substring(0, dot) : filename;
    }

    private static String truncate(String value, int maxLength) {
        if (value == null || value.length() <= maxLength) {
            return value;
        }
        return value.substring(0, maxLength);
    }

    private static String nullToEmpty(String value) {
        return value == null ? "" : value;
    }
}