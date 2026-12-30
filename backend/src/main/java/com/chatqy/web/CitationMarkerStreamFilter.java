package com.chatqy.web;

import java.util.regex.Pattern;

/**
 * 流式回答的引用标记过滤器：普通用户看不到 [1]、[2] 等引用标记。
 *
 * <p>大模型流式返回时一个标记可能被拆成多个 delta（例如 "[", "1", "]"），因此对末尾可能是
 * 标记前缀的部分（'[' 及其后的数字，或等待下一个字符的空白）先缓冲，确认不是标记后再放出。</p>
 */
public final class CitationMarkerStreamFilter {

    private static final Pattern COMPLETE_MARKER = Pattern.compile("[ \\t]*\\[\\d+]");
    private static final int MAX_MARKER_DIGITS = 6;

    private final StringBuilder pending = new StringBuilder();

    public String accept(String delta) {
        if (delta == null || delta.isEmpty()) {
            return "";
        }
        pending.append(delta);
        removeCompleteMarkers();
        int holdFrom = findHoldStart();
        if (holdFrom < 0) {
            String out = pending.toString();
            pending.setLength(0);
            return out;
        }
        if (holdFrom >= pending.length()) {
            return "";
        }
        String out = pending.substring(0, holdFrom);
        pending.delete(0, holdFrom);
        return out;
    }

    public String flush() {
        removeCompleteMarkers();
        String out = pending.toString();
        pending.setLength(0);
        return out;
    }

    private void removeCompleteMarkers() {
        String cleaned = COMPLETE_MARKER.matcher(pending).replaceAll("");
        if (cleaned.length() != pending.length()) {
            pending.setLength(0);
            pending.append(cleaned);
        }
    }

    private int findHoldStart() {
        int length = pending.length();
        if (length == 0) {
            return -1;
        }
        // 1) 末尾是 '[' 或 '[数字'，可能是还没闭合的 [1] 标记
        int lastOpen = pending.lastIndexOf("[");
        if (lastOpen >= 0) {
            String afterOpen = pending.substring(lastOpen + 1);
            if (afterOpen.chars().allMatch(Character::isDigit)
                    && afterOpen.length() <= MAX_MARKER_DIGITS) {
                int start = lastOpen;
                while (start > 0 && (pending.charAt(start - 1) == ' ' || pending.charAt(start - 1) == '\t')) {
                    start--;
                }
                return start;
            }
        }
        // 2) 末尾是水平空白，下一个 delta 可能以 [1] 开头，先把空白扣住
        int end = length;
        while (end > 0 && (pending.charAt(end - 1) == ' ' || pending.charAt(end - 1) == '\t')) {
            end--;
        }
        return end < length ? end : -1;
    }
}