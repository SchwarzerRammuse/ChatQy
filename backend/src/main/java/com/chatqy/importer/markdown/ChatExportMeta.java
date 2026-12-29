package com.chatqy.importer.markdown;

/**
 * 导出文件 YAML frontmatter 中的元数据。
 */
public record ChatExportMeta(
        String title,
        String platform,
        String conversation,
        String conversationId,
        String chatType,
        String account,
        String exportedAt,
        Integer declaredMessageCount,
        String timeRange) {
}