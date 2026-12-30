package com.chatqy.manage;

/** 导出原始 Markdown 文件内容。 */
public record ExportFile(String filename, byte[] content) {
}