package com.chatqy.importer.chunk;

import java.util.ArrayList;
import java.util.List;

import com.knuddels.jtokkit.Encodings;
import com.knuddels.jtokkit.api.Encoding;
import com.knuddels.jtokkit.api.EncodingType;

/**
 * 基于 jtokkit CL100K_BASE 的 token 计数器。
 *
 * <p>CL100K 与 Spring AI TokenTextSplitter 默认使用的编码一致；
 * bge-m3 的 tokenizer 不同，这里把切片大小作为“预算”使用，后续可替换实现。</p>
 */
public final class JtokkitTokenCounter implements TokenCounter {

    private final Encoding encoding;

    public JtokkitTokenCounter() {
        this(Encodings.newDefaultEncodingRegistry().getEncoding(EncodingType.CL100K_BASE));
    }

    public JtokkitTokenCounter(Encoding encoding) {
        if (encoding == null) {
            throw new IllegalArgumentException("encoding 不能为空");
        }
        this.encoding = encoding;
    }

    @Override
    public int count(String text) {
        if (text == null || text.isEmpty()) {
            return 0;
        }
        return encoding.countTokensOrdinary(text);
    }

    @Override
    public String truncate(String text, int maxTokens) {
        if (text == null || text.isEmpty() || maxTokens <= 0) {
            return "";
        }
        if (count(text) <= maxTokens) {
            return text;
        }
        if (maxTokens == 1) {
            return "…";
        }

        // 给省略号预留 1 个 token，再找不超过预算的最长字符前缀。
        int budget = maxTokens - 1;
        int low = 0;
        int high = text.length();
        while (low < high) {
            int mid = (low + high + 1) >>> 1;
            int safeMid = prefixBoundary(text, mid);
            if (count(text.substring(0, safeMid)) <= budget) {
                low = mid;
            } else {
                high = mid - 1;
            }
        }
        low = prefixBoundary(text, low);
        return text.substring(0, low).stripTrailing() + "…";
    }

    @Override
    public List<String> split(String text, int maxTokens, int overlapTokens) {
        if (text == null || text.isEmpty()) {
            return List.of();
        }
        if (maxTokens <= 0) {
            throw new IllegalArgumentException("maxTokens 必须大于 0");
        }
        if (overlapTokens < 0 || overlapTokens >= maxTokens) {
            throw new IllegalArgumentException("overlapTokens 必须满足 0 <= overlapTokens < maxTokens");
        }
        if (count(text) <= maxTokens) {
            return List.of(text);
        }

        List<String> pieces = new ArrayList<>();
        int length = text.length();
        int start = 0;

        while (start < length) {
            int end = longestPrefixEnd(text, start, maxTokens);
            if (end <= start) {
                // 极短预算下的兜底：至少推进一个 code point，避免死循环。
                end = Math.min(length, text.offsetByCodePoints(start, 1));
            }
            String piece = text.substring(start, end).strip();
            if (!piece.isEmpty()) {
                pieces.add(piece);
            }
            if (end >= length) {
                break;
            }

            int nextStart;
            if (overlapTokens == 0) {
                nextStart = end;
            } else {
                nextStart = shortestSuffixStart(text, start, end, overlapTokens);
                if (nextStart <= start || nextStart >= end) {
                    // 保证每次至少向前推进到 end，避免死循环。
                    nextStart = end;
                }
            }
            while (nextStart < end && Character.isWhitespace(text.charAt(nextStart))) {
                nextStart++;
            }
            start = nextStart;
        }
        return pieces;
    }

    /** 返回 [start, end) 中不超过 maxTokens 的最长前缀结束位置。 */
    private int longestPrefixEnd(String text, int start, int maxTokens) {
        int low = start;
        int high = text.length();
        while (low < high) {
            int mid = (low + high + 1) >>> 1;
            int safeMid = prefixBoundary(text, mid);
            if (count(text.substring(start, safeMid)) <= maxTokens) {
                low = mid;
            } else {
                high = mid - 1;
            }
        }
        int safeLow = prefixBoundary(text, low);
        return Math.max(start, safeLow);
    }

    /** 返回 [start, end) 中不超过 maxTokens 的最长后缀起始位置。 */
    private int shortestSuffixStart(String text, int start, int end, int maxTokens) {
        int low = start;
        int high = end;
        while (low < high) {
            int mid = (low + high) >>> 1;
            int safeMid = suffixBoundary(text, mid, end);
            if (count(text.substring(safeMid, end)) <= maxTokens) {
                high = mid;
            } else {
                low = mid + 1;
            }
        }
        int result = suffixBoundary(text, low, end);
        return Math.min(result, end);
    }

    /** mid 落在代理对中间时，将前缀截断点回退到高代理之前。 */
    private static int prefixBoundary(String text, int index) {
        if (index <= 0) {
            return 0;
        }
        if (index < text.length() && Character.isLowSurrogate(text.charAt(index))
                && Character.isHighSurrogate(text.charAt(index - 1))) {
            return index - 1;
        }
        return index;
    }

    /** mid 落在代理对中间时，将后缀起点前移到低代理之后。 */
    private static int suffixBoundary(String text, int index, int end) {
        if (index <= 0 || index >= end) {
            return index;
        }
        if (Character.isLowSurrogate(text.charAt(index))
                && Character.isHighSurrogate(text.charAt(index - 1))) {
            return index + 1;
        }
        return index;
    }
}