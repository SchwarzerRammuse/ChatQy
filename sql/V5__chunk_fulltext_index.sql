-- V5：混合检索（dense 向量 + MySQL ngram 全文关键词）所需的全文索引
-- 说明：MySQL 5.7 默认 ngram_token_size=2，中文按二元切分；
-- 回滚：ALTER TABLE chunk DROP INDEX ft_chunk_text;
ALTER TABLE chunk
  ADD FULLTEXT INDEX ft_chunk_text (text) WITH PARSER ngram;