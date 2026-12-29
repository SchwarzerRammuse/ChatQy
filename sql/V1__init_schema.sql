-- ChatQy 第一阶段核心表（MySQL 5.7+，utf8mb4）
CREATE DATABASE IF NOT EXISTS chatqy
  DEFAULT CHARACTER SET utf8mb4
  DEFAULT COLLATE utf8mb4_unicode_ci;

USE chatqy;

-- 1. 用户与角色（admin / normal）
CREATE TABLE IF NOT EXISTS app_user (
  id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  username VARCHAR(64) NOT NULL,
  password_hash VARCHAR(100) NOT NULL,
  role VARCHAR(16) NOT NULL DEFAULT 'normal' COMMENT 'admin / normal',
  status TINYINT NOT NULL DEFAULT 1 COMMENT '1=启用，0=禁用',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  UNIQUE KEY uk_app_user_username (username)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='用户';

-- 2. 语料文件（对应部署目录 source/ 下的 Markdown 文件）
CREATE TABLE IF NOT EXISTS corpus_file (
  id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  name VARCHAR(128) NOT NULL COMMENT '群名/会话名',
  platform VARCHAR(16) NOT NULL COMMENT 'wechat / qq',
  chat_type VARCHAR(16) NOT NULL COMMENT 'group / private',
  external_conversation_id VARCHAR(128) NULL COMMENT '导出文件中的 conversation_id',
  relative_path VARCHAR(512) NOT NULL COMMENT '相对部署目录的 source 路径',
  file_hash CHAR(64) NOT NULL COMMENT '文件 SHA-256',
  file_size BIGINT UNSIGNED NOT NULL DEFAULT 0,
  exported_at DATETIME NULL,
  declared_message_count INT UNSIGNED NOT NULL DEFAULT 0,
  parsed_message_count INT UNSIGNED NOT NULL DEFAULT 0,
  chunk_count INT UNSIGNED NOT NULL DEFAULT 0,
  self_sender VARCHAR(128) NULL COMMENT '语料中本人显示名',
  status VARCHAR(16) NOT NULL DEFAULT 'pending' COMMENT 'pending / importing / ready / failed',
  error_message VARCHAR(1000) NULL,
  created_by BIGINT UNSIGNED NULL,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  KEY idx_corpus_file_hash (file_hash),
  KEY idx_corpus_file_platform_conv (platform, external_conversation_id),
  CONSTRAINT fk_corpus_file_created_by FOREIGN KEY (created_by) REFERENCES app_user (id) ON DELETE SET NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='语料文件';

-- 3. 原始聊天消息（解析 Markdown 得到的逐条消息）
CREATE TABLE IF NOT EXISTS corpus_message (
  id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  corpus_id BIGINT UNSIGNED NOT NULL,
  seq INT UNSIGNED NOT NULL COMMENT '语料内消息顺序号，从 1 开始',
  message_time DATETIME NULL,
  sender VARCHAR(128) NULL,
  content_raw MEDIUMTEXT NOT NULL,
  content_text MEDIUMTEXT NOT NULL,
  msg_type VARCHAR(16) NOT NULL DEFAULT 'text' COMMENT 'text / media / empty / incomplete',
  is_placeholder TINYINT NOT NULL DEFAULT 0,
  quote_sender VARCHAR(128) NULL,
  quote_time TIME NULL,
  quote_text TEXT NULL,
  msg_hash CHAR(40) NOT NULL COMMENT 'SHA-1 去重键',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  UNIQUE KEY uk_corpus_message_hash (corpus_id, msg_hash),
  KEY idx_corpus_message_corpus_seq (corpus_id, seq),
  KEY idx_corpus_message_time (corpus_id, message_time),
  KEY idx_corpus_message_sender (corpus_id, sender),
  CONSTRAINT fk_corpus_message_corpus FOREIGN KEY (corpus_id) REFERENCES corpus_file (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='语料原始消息';

-- 4. 切片（与 Qdrant 通过 chunk.id 对齐）
CREATE TABLE IF NOT EXISTS chunk (
  id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  corpus_id BIGINT UNSIGNED NOT NULL,
  chunk_index INT UNSIGNED NOT NULL COMMENT '语料内切片顺序号',
  text MEDIUMTEXT NOT NULL COMMENT '格式化后的切片文本',
  token_count INT UNSIGNED NOT NULL,
  start_time DATETIME NOT NULL,
  end_time DATETIME NOT NULL,
  speakers JSON NOT NULL COMMENT '原始发送人显示名数组',
  message_ids JSON NOT NULL COMMENT '来源 corpus_message.id 数组',
  content_hash CHAR(64) NOT NULL COMMENT '切片内容 SHA-256',
  qdrant_point_id CHAR(36) NULL COMMENT 'Qdrant point id（UUID，Spring AI QdrantVectorStore 要求 UUID）',
  embedding_status VARCHAR(16) NOT NULL DEFAULT 'pending' COMMENT 'pending / indexed / failed',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  UNIQUE KEY uk_chunk_corpus_index (corpus_id, chunk_index),
  KEY idx_chunk_corpus_hash (corpus_id, content_hash),
  KEY idx_chunk_qdrant_point (qdrant_point_id),
  CONSTRAINT fk_chunk_corpus FOREIGN KEY (corpus_id) REFERENCES corpus_file (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='语料切片';

-- 5. 聊天会话
CREATE TABLE IF NOT EXISTS conversation (
  id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  user_id BIGINT UNSIGNED NOT NULL,
  corpus_id BIGINT UNSIGNED NOT NULL,
  persona_sender VARCHAR(128) NULL COMMENT '当前选择的虚拟群友',
  title VARCHAR(128) NULL,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  KEY idx_conversation_user (user_id, updated_at),
  KEY idx_conversation_corpus (corpus_id),
  CONSTRAINT fk_conversation_user FOREIGN KEY (user_id) REFERENCES app_user (id) ON DELETE CASCADE,
  CONSTRAINT fk_conversation_corpus FOREIGN KEY (corpus_id) REFERENCES corpus_file (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='聊天会话';

-- 6. 聊天记录与 token 用量
CREATE TABLE IF NOT EXISTS chat_message (
  id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  conversation_id BIGINT UNSIGNED NOT NULL,
  role VARCHAR(16) NOT NULL COMMENT 'user / assistant',
  content MEDIUMTEXT NOT NULL,
  citations JSON NULL COMMENT '引用的切片/消息信息',
  prompt_tokens INT UNSIGNED NOT NULL DEFAULT 0,
  completion_tokens INT UNSIGNED NOT NULL DEFAULT 0,
  total_tokens INT UNSIGNED NOT NULL DEFAULT 0,
  model VARCHAR(64) NULL,
  latency_ms INT UNSIGNED NULL,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  KEY idx_chat_message_conversation (conversation_id, id),
  CONSTRAINT fk_chat_message_conversation FOREIGN KEY (conversation_id) REFERENCES conversation (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='聊天记录';

-- 7. 参数配置（global 用 scope_id=0，conversation 用会话 id）
CREATE TABLE IF NOT EXISTS runtime_config (
  id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  scope VARCHAR(16) NOT NULL COMMENT 'global / conversation',
  scope_id BIGINT UNSIGNED NOT NULL DEFAULT 0 COMMENT 'global 时为 0，conversation 时为 conversation.id',
  config_type VARCHAR(16) NOT NULL COMMENT 'index / retrieval / generation / quota',
  config_key VARCHAR(64) NOT NULL,
  config_value VARCHAR(512) NOT NULL,
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  UNIQUE KEY uk_runtime_config_scope_key (scope, scope_id, config_key),
  KEY idx_runtime_config_type (config_type)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='RAG 与配额参数配置';