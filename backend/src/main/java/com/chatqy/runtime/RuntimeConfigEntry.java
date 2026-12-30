package com.chatqy.runtime;

import java.time.LocalDateTime;

/** runtime_config 表的一行。 */
public record RuntimeConfigEntry(
        long id,
        String scope,
        long scopeId,
        String configType,
        String configKey,
        String configValue,
        LocalDateTime updatedAt) {
}