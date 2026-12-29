package com.chatqy.importer.markdown;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.yaml.snakeyaml.Yaml;

/**
 * 解析微信/QQ 群聊导出 Markdown。
 *
 * <p>解析顺序：
 * 1. YAML frontmatter；
 * 2. 严格日期行 "## YYYY-MM-DD"（只认日期格式，避免正文里的 "## 1. ..." 被误判）；
 * 3. 消息标题 "**HH:MM · 发送人**"；
 * 4. 消息正文按块归属到上一条消息，再从正文中拆出引用块和系统事件。</p>
 */
public class MarkdownChatParser {

    private static final Pattern DAY_RE = Pattern.compile("^##\\s*(\\d{4}-\\d{2}-\\d{2})\\s*$");
    private static final Pattern MESSAGE_HEADER_RE = Pattern.compile("^\\*\\*(.*?)\\s*·\\s*(.*?)\\*\\*$");
    private static final Pattern TIME_RE = Pattern.compile("^\\d{1,2}:\\d{2}$");
    private static final Pattern QUOTE_HEADER_RE = Pattern.compile(
            "^>\\s*\\*\\*引用\\s+(.+?)(?:（(\\d{4}-\\d{2}-\\d{2})\\s+(\\d{1,2}:\\d{2})）|（(\\d{1,2}:\\d{2})）)?\\*\\*\\s*$");
    private static final Pattern SYSTEM_EVENT_RE = Pattern.compile("^\\*(\\d{1,2}:\\d{2})\\s*·\\s*(.+)\\*$");
    private static final Pattern PURE_PLACEHOLDER_RE = Pattern.compile("^(\\[[^\\]\\n]+\\]\\s*)+$");
    private static final DateTimeFormatter TIME_FORMATTER = DateTimeFormatter.ofPattern("H:mm");

    public ParsedChat parse(Path path) throws IOException {
        return parse(Files.readString(path, StandardCharsets.UTF_8));
    }

    public ParsedChat parse(String rawText) {
        String text = rawText == null ? "" : rawText;
        if (text.startsWith("\uFEFF")) {
            text = text.substring(1);
        }
        text = text.replace("\r\n", "\n").replace('\r', '\n');
        String[] lines = text.split("\n", -1);

        FrontmatterResult frontmatter = readFrontmatter(lines);
        ChatExportMeta meta = toMeta(frontmatter.values());

        List<ChatMessage> messages = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        LocalDate currentDate = null;
        int seq = 0;
        int i = frontmatter.bodyStart();

        while (i < lines.length) {
            String line = lines[i];

            Matcher dayMatcher = DAY_RE.matcher(line);
            if (dayMatcher.matches()) {
                currentDate = LocalDate.parse(dayMatcher.group(1));
                i++;
                continue;
            }

            Matcher messageMatcher = MESSAGE_HEADER_RE.matcher(line);
            if (messageMatcher.matches()) {
                String timeRaw = messageMatcher.group(1).trim();
                String speakerRaw = messageMatcher.group(2).trim();
                int headerLineNumber = i + 1;
                int j = i + 1;
                List<String> bodyLines = new ArrayList<>();
                while (j < lines.length
                        && !DAY_RE.matcher(lines[j]).matches()
                        && !MESSAGE_HEADER_RE.matcher(lines[j]).matches()) {
                    bodyLines.add(lines[j]);
                    j++;
                }
                seq++;
                messages.add(buildMessage(seq, currentDate, timeRaw, speakerRaw, bodyLines, headerLineNumber));
                i = j;
                continue;
            }

            i++;
        }

        if (meta.declaredMessageCount() != null) {
            long actual = messages.size() + messages.stream()
                    .mapToLong(m -> m.systemEvents().size())
                    .sum();
            if (meta.declaredMessageCount() != actual) {
                warnings.add("frontmatter message_count=" + meta.declaredMessageCount()
                        + "，实际解析顶层消息+系统事件=" + actual);
            }
        }

        return new ParsedChat(meta, messages, warnings);
    }

    private ChatMessage buildMessage(
            int seq,
            LocalDate date,
            String timeRaw,
            String speakerRaw,
            List<String> bodyLines,
            int lineNumber) {

        LocalTime time = parseTime(timeRaw);
        String speaker = speakerRaw == null ? "" : speakerRaw.trim();
        boolean incomplete = date == null || time == null || speaker.isEmpty();

        List<String> trimmedBody = trimBlankLines(bodyLines);
        String contentRaw = String.join("\n", trimmedBody);

        List<SystemEvent> systemEvents = new ArrayList<>();
        List<String> withoutEvents = new ArrayList<>();
        for (String line : trimmedBody) {
            Matcher eventMatcher = SYSTEM_EVENT_RE.matcher(line.trim());
            if (eventMatcher.matches()) {
                systemEvents.add(new SystemEvent(parseTime(eventMatcher.group(1)), eventMatcher.group(2).trim()));
            } else {
                withoutEvents.add(line);
            }
        }

        List<String> remaining = trimBlankLines(withoutEvents);
        QuoteBlock quote = null;
        int contentStart = 0;

        if (!remaining.isEmpty() && remaining.get(0).trim().startsWith(">")) {
            Matcher quoteMatcher = QUOTE_HEADER_RE.matcher(remaining.get(0).trim());
            if (quoteMatcher.matches()) {
                String quoteSender = quoteMatcher.group(1).trim();
                LocalDate quoteDate = quoteMatcher.group(2) != null
                        ? LocalDate.parse(quoteMatcher.group(2))
                        : null;
                LocalTime quoteTime = parseTime(
                        quoteMatcher.group(3) != null ? quoteMatcher.group(3) : quoteMatcher.group(4));
                List<String> quoteLines = new ArrayList<>();
                contentStart = 1;
                while (contentStart < remaining.size() && remaining.get(contentStart).trim().startsWith(">")) {
                    String quoteLine = remaining.get(contentStart).trim();
                    quoteLine = quoteLine.substring(1);
                    if (quoteLine.startsWith(" ")) {
                        quoteLine = quoteLine.substring(1);
                    }
                    quoteLines.add(quoteLine);
                    contentStart++;
                }
                quote = new QuoteBlock(quoteSender, quoteDate, quoteTime, joinTrimLines(quoteLines));
            }
        }

        String contentText = joinTrimLines(remaining.subList(contentStart, remaining.size()));
        boolean placeholder = !contentText.isBlank()
                && PURE_PLACEHOLDER_RE.matcher(contentText.trim()).matches();

        MessageType type;
        if (incomplete) {
            type = MessageType.INCOMPLETE;
        } else if (contentText.isBlank()) {
            type = MessageType.EMPTY;
        } else if (placeholder) {
            type = MessageType.MEDIA;
        } else {
            type = MessageType.TEXT;
        }

        LocalDateTime messageTime = (date != null && time != null)
                ? LocalDateTime.of(date, time)
                : null;

        return new ChatMessage(
                seq,
                date,
                time,
                messageTime,
                speaker.isEmpty() ? null : speaker,
                contentRaw,
                contentText,
                quote,
                systemEvents,
                type,
                placeholder,
                incomplete,
                lineNumber);
    }

    private FrontmatterResult readFrontmatter(String[] lines) {
        Map<String, Object> values = new LinkedHashMap<>();
        if (lines.length == 0 || !lines[0].trim().equals("---")) {
            return new FrontmatterResult(values, 0);
        }
        int end = -1;
        for (int i = 1; i < lines.length; i++) {
            if (lines[i].trim().equals("---")) {
                end = i;
                break;
            }
        }
        if (end < 0) {
            return new FrontmatterResult(values, 0);
        }
        String yamlText = String.join("\n", Arrays.copyOfRange(lines, 1, end));
        Object loaded = new Yaml().load(yamlText);
        if (loaded instanceof Map<?, ?> map) {
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                if (entry.getKey() != null) {
                    values.put(String.valueOf(entry.getKey()), entry.getValue());
                }
            }
        }
        return new FrontmatterResult(values, end + 1);
    }

    private ChatExportMeta toMeta(Map<String, Object> values) {
        return new ChatExportMeta(
                asString(values.get("title")),
                asString(values.get("platform")),
                asString(values.get("conversation")),
                asString(values.get("conversation_id")),
                asString(values.get("chat_type")),
                asString(values.get("account")),
                asString(values.get("exported_at")),
                asInteger(values.get("message_count")),
                asString(values.get("time_range")));
    }

    private static String asString(Object value) {
        return value == null ? null : String.valueOf(value);
    }

    private static Integer asInteger(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof Number number) {
            return number.intValue();
        }
        try {
            return Integer.parseInt(String.valueOf(value).trim());
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private static LocalTime parseTime(String raw) {
        if (raw == null || !TIME_RE.matcher(raw.trim()).matches()) {
            return null;
        }
        try {
            return LocalTime.parse(raw.trim(), TIME_FORMATTER);
        } catch (DateTimeParseException ex) {
            return null;
        }
    }

    private static List<String> trimBlankLines(List<String> lines) {
        int start = 0;
        int end = lines.size();
        while (start < end && lines.get(start).isBlank()) {
            start++;
        }
        while (end > start && lines.get(end - 1).isBlank()) {
            end--;
        }
        return new ArrayList<>(lines.subList(start, end));
    }

    private static String joinTrimLines(List<String> lines) {
        List<String> trimmed = trimBlankLines(lines);
        return trimmed.stream().collect(Collectors.joining("\n"));
    }

    private record FrontmatterResult(Map<String, Object> values, int bodyStart) {
    }
}