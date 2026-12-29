package com.chatqy.importer.chunk;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import com.chatqy.importer.markdown.ChatMessage;
import com.chatqy.importer.markdown.MessageType;
import com.chatqy.importer.markdown.QuoteBlock;

/**
 * 按“会话 + token 预算”把群聊消息切成检索切片。
 *
 * <p>规则：</p>
 * <ul>
 *   <li>超过 sessionGapMinutes 或跨天，切新会话，不跨会话重叠；</li>
 *   <li>纯占位符、不完整记录、空消息和系统事件不进切片；</li>
 *   <li>会话内凑到 targetTokens 后，下一条消息触发换片，单片不超过 maxTokens；</li>
 *   <li>换片时从上一片尾部取最多 overlapMessages 条、且总 token 不超过 overlapTokens 的消息做重叠；</li>
 *   <li>单条消息本身超过 maxTokens 时，按 token 窗口切分并保留重叠，消息仍归属原消息 seq。</li>
 * </ul>
 */
public class ChatChunker {

    private static final DateTimeFormatter MESSAGE_TIME_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
    private static final DateTimeFormatter QUOTE_TIME_FORMAT = DateTimeFormatter.ofPattern("H:mm");

    private final TokenCounter tokenCounter;
    private final ChunkingOptions options;
    private final int newlineTokens;

    public ChatChunker() {
        this(new JtokkitTokenCounter(), ChunkingOptions.defaults());
    }

    public ChatChunker(TokenCounter tokenCounter, ChunkingOptions options) {
        if (tokenCounter == null) {
            throw new IllegalArgumentException("tokenCounter 不能为空");
        }
        if (options == null) {
            throw new IllegalArgumentException("options 不能为空");
        }
        this.tokenCounter = tokenCounter;
        this.options = options;
        this.newlineTokens = tokenCounter.count("\n");
    }

    public List<ChatChunk> chunk(List<ChatMessage> messages) {
        if (messages == null || messages.isEmpty()) {
            return List.of();
        }

        List<ChatChunk> chunks = new ArrayList<>();
        List<ChunkEntry> current = new ArrayList<>();
        int currentTokens = 0;
        LocalDateTime previousTime = null;
        LocalDate previousDate = null;
        int nextIndex = 1;

        for (ChatMessage message : messages) {
            if (!isIndexable(message)) {
                continue;
            }

            boolean newSession = previousTime != null
                    && (!message.date().equals(previousDate)
                    || Duration.between(previousTime, message.messageTime()).toMinutes()
                    > options.sessionGapMinutes());
            previousTime = message.messageTime();
            previousDate = message.date();

            String formatted = formatMessage(message);
            int messageTokens = tokenCounter.count(formatted);

            if (messageTokens > options.maxTokens()) {
                if (!current.isEmpty()) {
                    chunks.add(buildChunk(nextIndex++, current));
                    current = new ArrayList<>();
                    currentTokens = 0;
                }
                for (String piece : tokenCounter.split(formatted, options.maxTokens(), options.overlapTokens())) {
                    chunks.add(buildChunk(nextIndex++, List.of(
                            new ChunkEntry(message, piece, tokenCounter.count(piece)))));
                }
                // 超长消息已经单独成片，下一条普通消息重新起一片。
                continue;
            }

            if (newSession && !current.isEmpty()) {
                chunks.add(buildChunk(nextIndex++, current));
                current = new ArrayList<>();
                currentTokens = 0;
            }

            int candidateTokens = current.isEmpty()
                    ? messageTokens
                    : currentTokens + newlineTokens + messageTokens;
            boolean reachedTarget = !current.isEmpty() && currentTokens >= options.targetTokens();
            boolean exceedsMax = !current.isEmpty() && candidateTokens > options.maxTokens();

            if (reachedTarget || exceedsMax) {
                List<ChunkEntry> previous = current;
                chunks.add(buildChunk(nextIndex++, previous));
                current = new ArrayList<>();
                currentTokens = 0;

                if (!newSession) {
                    List<ChunkEntry> overlap = selectOverlap(previous);
                    while (!overlap.isEmpty()) {
                        int overlapTokens = joinedTokens(overlap);
                        if (overlapTokens + newlineTokens + messageTokens <= options.maxTokens()) {
                            current.addAll(overlap);
                            currentTokens = overlapTokens;
                            break;
                        }
                        overlap.remove(0);
                    }
                }
            }

            current.add(new ChunkEntry(message, formatted, messageTokens));
            currentTokens = current.size() == 1
                    ? messageTokens
                    : currentTokens + newlineTokens + messageTokens;
        }

        if (!current.isEmpty()) {
            chunks.add(buildChunk(nextIndex, current));
        }
        return chunks;
    }

    public ChunkingOptions options() {
        return options;
    }

    private boolean isIndexable(ChatMessage message) {
        return message != null
                && !message.incomplete()
                && message.messageTime() != null
                && message.speaker() != null
                && !message.speaker().isBlank()
                && message.type() == MessageType.TEXT
                && !message.placeholder()
                && message.contentText() != null
                && !message.contentText().isBlank();
    }

    private String formatMessage(ChatMessage message) {
        StringBuilder sb = new StringBuilder();
        sb.append('[')
                .append(message.messageTime().format(MESSAGE_TIME_FORMAT))
                .append("] ")
                .append(message.speaker())
                .append('：')
                .append(message.contentText().strip());

        QuoteBlock quote = message.quote();
        if (quote != null) {
            String quoteText = quote.text() == null
                    ? ""
                    : quote.text().replaceAll("\\s+", " ").strip();
            if (!quoteText.isEmpty()) {
                sb.append("\n↳ 引用 ").append(quote.sender());
                if (quote.date() != null && quote.time() != null) {
                    sb.append('(')
                            .append(quote.date())
                            .append(' ')
                            .append(quote.time().format(QUOTE_TIME_FORMAT))
                            .append(')');
                } else if (quote.time() != null) {
                    sb.append('(').append(quote.time().format(QUOTE_TIME_FORMAT)).append(')');
                }
                sb.append('：').append(tokenCounter.truncate(quoteText, options.quoteMaxTokens()));
            }
        }
        return sb.toString();
    }

    private List<ChunkEntry> selectOverlap(List<ChunkEntry> previous) {
        if (options.overlapMessages() == 0 || options.overlapTokens() == 0 || previous.isEmpty()) {
            return new ArrayList<>();
        }
        List<ChunkEntry> overlap = new ArrayList<>();
        int tokens = 0;
        for (int i = previous.size() - 1; i >= 0 && overlap.size() < options.overlapMessages(); i--) {
            ChunkEntry entry = previous.get(i);
            int candidateTokens = overlap.isEmpty()
                    ? entry.tokens()
                    : entry.tokens() + newlineTokens + tokens;
            if (candidateTokens > options.overlapTokens()) {
                break;
            }
            overlap.add(0, entry);
            tokens = candidateTokens;
        }
        return overlap;
    }

    private int joinedTokens(List<ChunkEntry> entries) {
        if (entries.isEmpty()) {
            return 0;
        }
        int tokens = 0;
        for (ChunkEntry entry : entries) {
            tokens += entry.tokens();
        }
        return tokens + (entries.size() - 1) * newlineTokens;
    }

    private ChatChunk buildChunk(int index, List<ChunkEntry> entries) {
        String text = entries.stream()
                .map(ChunkEntry::formatted)
                .collect(Collectors.joining("\n"));
        int tokenCount = tokenCounter.count(text);
        LocalDateTime startTime = entries.get(0).message().messageTime();
        LocalDateTime endTime = entries.get(entries.size() - 1).message().messageTime();

        Set<String> speakers = new LinkedHashSet<>();
        Set<Integer> messageSeqs = new LinkedHashSet<>();
        for (ChunkEntry entry : entries) {
            speakers.add(entry.message().speaker());
            messageSeqs.add(entry.message().seq());
        }

        return new ChatChunk(
                index,
                text,
                tokenCount,
                startTime,
                endTime,
                new ArrayList<>(speakers),
                new ArrayList<>(messageSeqs),
                sha256(text));
    }

    private static String sha256(String text) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 不可用", ex);
        }
    }

    private record ChunkEntry(ChatMessage message, String formatted, int tokens) {
    }
}