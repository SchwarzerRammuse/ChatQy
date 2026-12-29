package com.chatqy.importer.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.chatqy.importer.chunk.ChatChunker;
import com.chatqy.importer.chunk.ChunkingOptions;
import com.chatqy.importer.markdown.MarkdownChatParser;
import com.chatqy.importer.repository.ChunkRecord;
import com.chatqy.importer.repository.CorpusFileRecord;
import com.chatqy.importer.repository.CorpusMessageRecord;
import com.chatqy.importer.repository.CorpusRepository;

class ChatImportServiceTest {

    private final InMemoryCorpusRepository repository = new InMemoryCorpusRepository();
    private final ChatImportService service = new ChatImportService(
            new MarkdownChatParser(),
            new ChatChunker(),
            repository);

    @Test
    void shouldImportParsedChatAndChunksWithMetadata() {
        Path root = Path.of("src/test/resources/fixtures");
        Path file = root.resolve("sample-chat.md");

        ImportResult result = service.importFile(root, file, 77L);

        assertThat(result.corpusId()).isEqualTo(42L);
        assertThat(result.relativePath()).isEqualTo("sample-chat.md");
        assertThat(result.fileHash()).hasSize(64);
        assertThat(result.parsedMessageCount()).isEqualTo(5);
        assertThat(result.chunkCount()).isEqualTo(2);
        assertThat(result.warnings()).isEmpty();

        CorpusFileRecord corpus = repository.insertedFile;
        assertThat(corpus.name()).isEqualTo("测试群");
        assertThat(corpus.platform()).isEqualTo("wechat");
        assertThat(corpus.chatType()).isEqualTo("group");
        assertThat(corpus.externalConversationId()).isEqualTo("test@chatroom");
        assertThat(corpus.relativePath()).isEqualTo("sample-chat.md");
        assertThat(corpus.fileHash()).isEqualTo(result.fileHash());
        assertThat(corpus.fileSize()).isPositive();
        assertThat(corpus.exportedAt()).isEqualTo(LocalDateTime.of(2026, 12, 29, 10, 0));
        assertThat(corpus.declaredMessageCount()).isEqualTo(6);
        assertThat(corpus.parsedMessageCount()).isEqualTo(5);
        assertThat(corpus.chunkCount()).isEqualTo(2);
        assertThat(corpus.selfSender()).isNull();
        assertThat(corpus.status()).isEqualTo("importing");
        assertThat(corpus.createdBy()).isEqualTo(77L);

        assertThat(repository.insertedMessages).hasSize(5);
        CorpusMessageRecord reply = repository.insertedMessages.get(1);
        assertThat(reply.seq()).isEqualTo(2);
        assertThat(reply.sender()).isEqualTo("李四");
        assertThat(reply.contentText()).isEqualTo("收到，+1");
        assertThat(reply.quoteSender()).isEqualTo("张三");
        assertThat(reply.quoteTime()).isEqualTo(LocalTime.of(9, 0));
        assertThat(reply.quoteText()).isEqualTo("大家好");
        assertThat(reply.msgHash()).hasSize(40);

        CorpusMessageRecord media = repository.insertedMessages.get(3);
        assertThat(media.msgType()).isEqualTo("media");
        assertThat(media.placeholder()).isTrue();

        assertThat(repository.insertedMessages.stream().map(CorpusMessageRecord::msgHash).distinct().count())
                .isEqualTo(5);

        assertThat(repository.insertedChunks).hasSize(2);
        ChunkRecord firstChunk = repository.insertedChunks.get(0);
        assertThat(firstChunk.chunkIndex()).isEqualTo(1);
        assertThat(firstChunk.speakers()).containsExactly("张三", "李四", "王五");
        assertThat(firstChunk.messageIds()).containsExactly(1001L, 1002L, 1003L);
        assertThat(firstChunk.contentHash()).hasSize(64);
        assertThat(firstChunk.embeddingStatus()).isEqualTo("pending");
        assertThat(firstChunk.startTime()).isEqualTo(LocalDateTime.of(2025, 5, 1, 9, 0));

        ChunkRecord secondChunk = repository.insertedChunks.get(1);
        assertThat(secondChunk.chunkIndex()).isEqualTo(2);
        assertThat(secondChunk.messageIds()).containsExactly(1005L);

        assertThat(repository.finalStatus).isEqualTo("ready");
        assertThat(repository.finalChunkCount).isEqualTo(2);
        assertThat(repository.finalErrorMessage).isNull();
    }

    @Test
    void shouldMapPrivateChatTypeAndNormalizePlatform(@TempDir Path root) throws Exception {
        Path file = root.resolve("qq/private.md");
        Files.createDirectories(file.getParent());
        Files.writeString(file, """
                ---
                title: "私聊测试"
                platform: "QQ"
                conversation: "多会说"
                conversation_id: "u_1"
                chat_type: "私聊"
                exported_at: "2026-12-29T09:36:36+08:00"
                message_count: 1
                ---

                ## 2025-06-02

                **10:01 · 小李**

                你好
                """, StandardCharsets.UTF_8);

        ImportResult result = service.importFile(root, file);

        assertThat(result.parsedMessageCount()).isEqualTo(1);
        assertThat(result.chunkCount()).isEqualTo(1);
        assertThat(result.relativePath()).isEqualTo("qq/private.md");
        assertThat(repository.insertedFile.name()).isEqualTo("多会说");
        assertThat(repository.insertedFile.platform()).isEqualTo("qq");
        assertThat(repository.insertedFile.chatType()).isEqualTo("private");
        assertThat(repository.insertedFile.exportedAt()).isEqualTo(LocalDateTime.of(2026, 12, 29, 9, 36, 36));
        assertThat(repository.insertedFile.createdBy()).isNull();
    }

    @Test
    void shouldAllowCorpusWithNoIndexableChunks(@TempDir Path root) throws Exception {
        Path file = root.resolve("empty.md");
        Files.writeString(file, """
                ---
                title: "只有图片"
                platform: "wechat"
                chat_type: "群聊"
                ---

                ## 2025-06-02

                **10:01 · 小李**

                [图片]
                """, StandardCharsets.UTF_8);

        ImportResult result = service.importFile(root, file);

        assertThat(result.parsedMessageCount()).isEqualTo(1);
        assertThat(result.chunkCount()).isZero();
        assertThat(repository.insertedChunks).isEmpty();
        assertThat(repository.finalStatus).isEqualTo("ready");
        assertThat(repository.finalChunkCount).isZero();
    }

    @Test
    void shouldRejectMissingOrOutsideSourceRoot() {
        Path root = Path.of("src/test/resources/fixtures");
        assertThatThrownBy(() -> service.importFile(root, root.resolve("not-exists.md")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("不存在");

        assertThatThrownBy(() -> service.importFile(root, Path.of("pom.xml")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("source");

        assertThatThrownBy(() -> service.importFile(null, root.resolve("sample-chat.md")))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void shouldFailWhenChunkReferencesMissingMessage() {
        repository.dropSeq = 3;

        assertThatThrownBy(() -> service.importFile(
                Path.of("src/test/resources/fixtures"),
                Path.of("src/test/resources/fixtures/sample-chat.md")))
                .isInstanceOf(CorpusImportException.class)
                .hasMessageContaining("seq=3");
        assertThat(repository.insertedChunks).isEmpty();
        assertThat(repository.finalStatus).isNull();
    }

    private static class InMemoryCorpusRepository implements CorpusRepository {

        long nextCorpusId = 42L;
        CorpusFileRecord insertedFile;
        List<CorpusMessageRecord> insertedMessages = new ArrayList<>();
        Map<Integer, Long> seqToId = new LinkedHashMap<>();
        List<ChunkRecord> insertedChunks = new ArrayList<>();
        String finalStatus;
        int finalChunkCount;
        String finalErrorMessage;
        Integer dropSeq;

        @Override
        public long insertCorpusFile(CorpusFileRecord record) {
            this.insertedFile = record;
            return nextCorpusId;
        }

        @Override
        public void insertMessages(long corpusId, List<CorpusMessageRecord> messages) {
            this.insertedMessages = List.copyOf(messages);
            seqToId.clear();
            for (CorpusMessageRecord message : messages) {
                seqToId.put(message.seq(), 1000L + message.seq());
            }
        }

        @Override
        public Map<Integer, Long> findMessageIdsBySeq(long corpusId) {
            Map<Integer, Long> result = new LinkedHashMap<>(seqToId);
            if (dropSeq != null) {
                result.remove(dropSeq);
            }
            return result;
        }

        @Override
        public void insertChunks(long corpusId, List<ChunkRecord> chunks) {
            this.insertedChunks = List.copyOf(chunks);
        }

        @Override
        public void updateCorpusStatus(long corpusId, String status, int chunkCount, String errorMessage) {
            this.finalStatus = status;
            this.finalChunkCount = chunkCount;
            this.finalErrorMessage = errorMessage;
        }
    }
}