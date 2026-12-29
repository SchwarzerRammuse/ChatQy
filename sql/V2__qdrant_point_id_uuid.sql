-- Spring AI QdrantVectorStore 使用 UUID 作为 Qdrant point id，
-- 因此 qdrant_point_id 需要从 BIGINT 改为 CHAR(36)。
USE chatqy;

ALTER TABLE chunk
  MODIFY COLUMN qdrant_point_id CHAR(36) NULL
  COMMENT 'Qdrant point id（UUID，Spring AI QdrantVectorStore 要求 UUID）';
