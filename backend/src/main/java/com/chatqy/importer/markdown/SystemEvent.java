package com.chatqy.importer.markdown;

import java.time.LocalTime;

/**
 * 消息正文中夹带的系统事件（撤回、拍一拍、改群名等）。
 */
public record SystemEvent(LocalTime time, String text) {
}