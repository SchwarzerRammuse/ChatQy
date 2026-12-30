-- 会话级调试模式：conversation.debug_enabled 控制该会话之后的聊天是否采集调试链路；
-- chat_message.debug_trace 保存每条助手回答对应的完整检索/上下文/prompt/生成链路 JSON。
USE chatqy;

ALTER TABLE conversation
  ADD COLUMN debug_enabled TINYINT(1) NOT NULL DEFAULT 0 COMMENT '是否开启会话级调试模式（1=开启）' AFTER title;

ALTER TABLE chat_message
  ADD COLUMN debug_trace LONGTEXT NULL COMMENT '调试模式下的完整数据链路 JSON' AFTER latency_ms;
