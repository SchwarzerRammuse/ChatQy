package com.chatqy.importer.repository;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Test;

class JsonArraysTest {

    @Test
    void shouldSerializeStringArrayWithEscapes() {
        assertThat(JsonArrays.stringArray(List.of("张三", "a\"b", "c\\d", "line1\nline2")))
                .isEqualTo("[\"张三\",\"a\\\"b\",\"c\\\\d\",\"line1\\nline2\"]");
        assertThat(JsonArrays.stringArray(List.of("\u0001"))).isEqualTo("[\"\\u0001\"]");
        assertThat(JsonArrays.stringArray(List.of())).isEqualTo("[]");
        assertThat(JsonArrays.stringArray(null)).isEqualTo("[]");
    }

    @Test
    void shouldSerializeLongArray() {
        assertThat(JsonArrays.longArray(List.of(1L, 2L, 3L))).isEqualTo("[1,2,3]");
        assertThat(JsonArrays.longArray(Arrays.asList(1L, null, 3L))).isEqualTo("[1,null,3]");
        assertThat(JsonArrays.longArray(List.of())).isEqualTo("[]");
    }
}