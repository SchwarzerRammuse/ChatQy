-- ChatQy 第四阶段：统一知识库（会话不再绑定语料）+ 真实群友与发言人昵称映射
USE chatqy;

-- 1. 真实群友（聊天时可选择的虚拟群友）
CREATE TABLE IF NOT EXISTS group_member (
  id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  name VARCHAR(64) NOT NULL COMMENT '真实群友显示名（唯一）',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  UNIQUE KEY uk_group_member_name (name)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='真实群友（虚拟群友人设）';

-- 2. 语料原始发言人昵称 -> 真实群友 的映射（按语料区分，避免不同群同名昵称混淆）
CREATE TABLE IF NOT EXISTS corpus_speaker_member (
  corpus_id BIGINT UNSIGNED NOT NULL,
  speaker VARCHAR(128) NOT NULL COMMENT '语料里的原始发言人昵称',
  member_id BIGINT UNSIGNED NOT NULL,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (corpus_id, speaker),
  KEY idx_csm_member (member_id),
  CONSTRAINT fk_csm_corpus FOREIGN KEY (corpus_id) REFERENCES corpus_file (id) ON DELETE CASCADE,
  CONSTRAINT fk_csm_member FOREIGN KEY (member_id) REFERENCES group_member (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='语料发言人与真实群友映射';

-- 3. 会话不再绑定语料，改为绑定真实群友（可为空=通用群聊问答）
ALTER TABLE conversation DROP FOREIGN KEY fk_conversation_corpus;
ALTER TABLE conversation DROP INDEX idx_conversation_corpus;
ALTER TABLE conversation DROP COLUMN corpus_id;
ALTER TABLE conversation
  ADD COLUMN persona_member_id BIGINT UNSIGNED NULL COMMENT '虚拟群友 group_member.id；空表示通用问答' AFTER user_id,
  ADD KEY idx_conversation_persona_member (persona_member_id),
  ADD CONSTRAINT fk_conversation_persona_member FOREIGN KEY (persona_member_id) REFERENCES group_member (id) ON DELETE SET NULL;

-- 4. 评测问题不再绑定语料，支持跨全部语料的全库检索评测
ALTER TABLE evaluation_question DROP FOREIGN KEY fk_eval_question_corpus;
ALTER TABLE evaluation_question DROP INDEX idx_eval_question_corpus;
ALTER TABLE evaluation_question DROP COLUMN corpus_id;

ALTER TABLE evaluation_run DROP FOREIGN KEY fk_eval_run_corpus;
ALTER TABLE evaluation_run DROP INDEX idx_eval_run_corpus;
ALTER TABLE evaluation_run DROP COLUMN corpus_id;