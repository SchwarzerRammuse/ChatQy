package com.chatqy.importer.repository;

import java.util.List;
import java.util.stream.Collectors;

/** 极简 JSON 数组序列化，避免为两个一维数组引入额外依赖。 */
final class JsonArrays {

    private JsonArrays() {
    }

    static String stringArray(List<String> values) {
        if (values == null || values.isEmpty()) {
            return "[]";
        }
        return values.stream()
                .map(v -> quote(v == null ? "" : v))
                .collect(Collectors.joining(",", "[", "]"));
    }

    static String longArray(List<Long> values) {
        if (values == null || values.isEmpty()) {
            return "[]";
        }
        return values.stream()
                .map(v -> v == null ? "null" : v.toString())
                .collect(Collectors.joining(",", "[", "]"));
    }

    static String quote(String value) {
        StringBuilder sb = new StringBuilder(value.length() + 2);
        sb.append('"');
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '"' -> sb.append("\\\"");
                case '\\' -> sb.append("\\\\");
                case '\b' -> sb.append("\\b");
                case '\f' -> sb.append("\\f");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                case '\t' -> sb.append("\\t");
                default -> {
                    if (c < 0x20) {
                        sb.append(String.format("\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
                }
            }
        }
        sb.append('"');
        return sb.toString();
    }
}