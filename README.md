# ChatQy

群聊 RAG 知识库与群友模拟器（实战学习项目）。

技术栈：Java 21 + Spring Boot 4.2 + Spring AI 2.1 + MySQL 5.7 + Qdrant + Vue 3。

## 目录结构

```text
ChatQy/
├── backend/       # Spring Boot 后端（RAG、认证、管理端、评测、数据分析）
├── frontend/      # Vue 3 前端（chat 端 + manage 管理后台）
├── source/        # 上传/导入的原始群聊 Markdown（不提交 Git）
├── sql/           # MySQL 建表/迁移脚本（V1 -> V2 -> V3 -> V4 -> V5 -> V6）
├── .env.example   # 配置模板
├── .gitignore
└── README.md
```

## 第一阶段目标

先跑通核心 RAG 最小闭环：

1. 导入群聊 Markdown 语料；
2. 解析消息并按规则切分；
3. 写入 Qdrant；
4. 检索、rerank、带引用回答；
5. 保存会话与聊天历史。

## 当前进度

- [x] 后端骨架与 7 张核心表（MySQL 5.7）
- [x] Markdown 群聊解析器（微信 / QQ，含引用块、系统事件、占位符、不完整记录）
- [x] 群聊切片器（会话切分、token 预算、相邻切片 overlap、长消息窗口切分）
- [x] MySQL 语料入库服务（事务内写入 `corpus_file`、`corpus_message`、`chunk`，切片记录 `message_ids` 映射；已验证可导入真实样本）
- [x] 向量化与 Qdrant 入库（Spring AI `EmbeddingModel` + `QdrantVectorStore`，分批写入并回填 `chunk.qdrant_point_id`；已验证真实 embedding、Qdrant upsert 与相似度检索）
- [x] 向量召回服务（Spring AI `SearchRequest` + `FilterExpressionBuilder`，支持 `topK`、相似度阈值、全库检索与按人设映射 `(corpus_id, speaker)` 范围过滤）
- [x] 混合检索 + rerank 精排流水线（dense 向量召回 + MySQL ngram 全文关键词召回 -> RRF 融合取 30 条 -> `BAAI/bge-reranker-v2-m3` 精排 -> 最低分阈值过滤 -> 取 top 5；已验证真实 Qdrant + MySQL 全文索引 + rerank API）
- [x] 上下文组装与 RAG 回答（`PromptContextBuilder`：去重、引用编号、上下文 token 预算；`ChatGenerationService`：Spring AI `ChatClient` 调 DeepSeek 生成带引用回答并返回 token 用量；已验证真实全链路）
- [x] 流式输出、会话/聊天记录落库与接口
- [x] 登录注册、会话归属隔离与 Vue 3 chat 前端
- [x] 管理后台后端与前端：用户管理、语料上传/导出/删除、异步向量化与 HNSW 参数、运行参数 global/local 覆盖、测试评测（hit/recall/mrr）、数据分析（token 用量与会话记录）
- [x] 全链路集成冒烟（API + 无头 Chrome UI）与三份真实群聊语料导入（共 25,697 + 13,441 + 28,341 条消息、9,952 个候选切片，向量化由管理后台按需启动）
- [x] 统一知识库与群友映射改造：所有语料统一检索（会话不再绑定语料，评测不再绑定语料）；新增真实群友（`group_member`）与语料发言人昵称映射（`corpus_speaker_member`，按语料区分、多对一）；chat 端只能选择已映射的群友，未映射的群友仅可在「管理后台 → 群友管理」中配置
- [x] 人设范围隔离 + 混合检索 + rerank 最低分阈值：带人设会话只检索该群友映射的 `(corpus_id, speaker)` 切片（通用会话仍全库）；dense + MySQL 关键词双路召回经 RRF 融合后进入 rerank，再丢弃低于 `rerank.min_score`（默认 0.2）的候选；修复跨语料/跨发言人串台
- [x] 短期记忆：会话把最近最多 6 轮 user/assistant 消息（按 `maxTokens=1200` 从新到旧裁剪）带入生成提示词，用于理解上下文和指代；历史回答里的 `[1]` 引用标记会先剔除；当前检索仍使用本轮问题（检索层问题改写待后续实现）
- [x] 会话级 debug 模式（仅管理员）：管理员可按会话开启/关闭调试；开启后该会话每次问答都会采集完整数据链路（请求参数、人设范围、Dense 召回、MySQL 关键词召回、RRF 融合、rerank 精排与过滤、最终上下文、system/user prompt、生成用量与耗时），随助手消息持久化到 `chat_message.debug_trace`，可在聊天界面展开 `Debug 链路` 面板回看；普通用户不能开启，接口与 SSE/历史也会剥离 `citations` 和 `debugTrace`

### 切片策略

参数配置在 `backend/src/main/resources/application.yml` 的 `chatqy.chunking` 下：

- 相邻消息间隔超过 30 分钟，或跨天，切新会话；
- 纯占位符、不完整记录、空消息与系统事件不进切片；
- 会话内目标 300 token、单切片上限 450 token；
- 换片时最多保留上一切片最后 2 条消息、总预算 60 token 作为 overlap；
- 单条消息超过 450 token 时按 token 窗口切分并保留重叠；
- token 计数使用 jtokkit CL100K_BASE，作为切片预算；引用原文默认截断到 60 token。

## 本地配置

复制 `.env.example` 为 `.env`，填写：

- `LLM_API_KEY`：DeepSeek API Key
- `EMBEDDING_API_KEY`：硅基流动 API Key（`BAAI/bge-m3`）
- `MYSQL_HOST / MYSQL_PORT / MYSQL_DATABASE / MYSQL_USER / MYSQL_PASSWORD`：本地 MySQL 5.7 连接信息

`.env` 与真实群聊语料 `source/` 不提交 Git。

## 数据库初始化

按顺序执行（任一步已执行可跳过）：

```bash
mysql -u root -p < sql/V1__init_schema.sql
mysql -u root -p < sql/V2__qdrant_point_id_uuid.sql
mysql -u root -p < sql/V3__evaluation.sql
mysql -u root -p < sql/V4__unified_corpus_and_members.sql
mysql -u root -p < sql/V5__chunk_fulltext_index.sql
mysql -u root -p < sql/V6__conversation_debug_trace.sql
```

- `V1__init_schema.sql`：用户、语料、消息、切片、会话、聊天记录、运行参数等核心表；
- `V2__qdrant_point_id_uuid.sql`：`chunk.qdrant_point_id` 从 BIGINT 改为 CHAR(36)（旧库迁移用）；
- `V3__evaluation.sql`：测试问题、期望切片、评测运行三张表；
- `V4__unified_corpus_and_members.sql`：新增 `group_member`、`corpus_speaker_member` 两张表；`conversation` 去掉 `corpus_id`、新增 `persona_member_id`（人设名称快照仍在 `persona_sender`）；`evaluation_question` / `evaluation_run` 去掉 `corpus_id`。已有语料与 Qdrant 切片无需重新向量化（`corpus_id` 仍保存在 Qdrant payload 中作为来源元数据）。
- `V5__chunk_fulltext_index.sql`：给 `chunk.text` 增加 `FULLTEXT INDEX ft_chunk_text WITH PARSER ngram`，供混合检索的关键词分支使用（MySQL 5.7 默认 `ngram_token_size=2`，中文按二元切分）；回滚可执行 `ALTER TABLE chunk DROP INDEX ft_chunk_text;`。
- `V6__conversation_debug_trace.sql`：`conversation` 增加 `debug_enabled TINYINT(1) NOT NULL DEFAULT 0`，`chat_message` 增加 `debug_trace LONGTEXT NULL`（保存调试模式下的完整链路 JSON）；回滚可删除这两列。

## Qdrant 与向量化

- 使用 Spring AI 的 OpenAI 兼容 `EmbeddingModel` 调用硅基流动 `BAAI/bge-m3`（1024 维）；向量库使用 Spring AI 的 `QdrantVectorStore`。
- Spring AI 通过 Qdrant **gRPC 端口 6334** 连接（HTTP 6333 不用于向量读写），collection 默认 `chatqy_chunks`，Cosine 距离，1024 维；启动后端前需要先启动本地 Qdrant。
- `QdrantVectorStore` 要求 `Document.id` 是 UUID，因此 `chunk.qdrant_point_id` 存 `CHAR(36)`，由 `chunk.id` 生成确定性 UUID v3：重试时覆盖同一个点，不会产生重复向量。
- Qdrant payload 字段：`text`（切片正文）、`chunk_id`、`corpus_id`、`chunk_index`、`token_count`、`speakers`、`start_ts`、`end_ts`（Asia/Shanghai epoch 秒）。
- 注意：Spring AI 的 Qdrant payload 转换会保留 `Integer` 数值，把 `Long` 转成字符串；需要做数值过滤的字段在 metadata 中都使用 `int`。
- `ChunkVectorIndexService` 按 `chatqy.indexing.batch-size` 分批处理 pending 切片；单批失败会标记 `failed`，可用 `retryFailed(corpusId)` 重置并重试。

## 向量召回与混合检索

- `ChunkRetrievalService` 封装 Spring AI `VectorStore.similaritySearch(SearchRequest)`，默认参数在 `chatqy.retrieval`：`top-k: 10`、`similarity-threshold: 0.0`、`keyword-top-k: 30`、`rrf-k: 60`。
- `SearchRequest.query` 会由 Spring AI 调用 `EmbeddingModel` 向量化；`topK` 和 `similarityThreshold` 会传给 Qdrant，阈值按余弦相似度（越高越相近）生效，因为 `QdrantVectorStore` 把 `similarityThreshold` 直接设置为 Qdrant 的 `scoreThreshold`。
- 通用会话（`persona_member_id` 为空）不附加过滤条件，在整个知识库（所有语料）中召回；带人设会话由 `ConversationChatService` 通过 `MemberLookup.findSpeakerScopes(memberId)` 取出该群友的 `(corpus_id, speaker)` 映射，构造 `OR(AND(corpus_id=?, speakers IN [speaker]))` 过滤表达式，只召回该群友映射的语料与发言人切片。人设映射为空时返回空结果，**不会回退全库**。
- 关键词分支由 `KeywordChunkRetrievalService` 实现：用 MySQL `MATCH(ch.text) AGAINST(? IN NATURAL LANGUAGE MODE)` 查询已入 Qdrant 的切片（`embedding_status='indexed'`），带人设会话同样按 `(corpus_id, speaker)` 用 `corpus_id` + `JSON_CONTAINS(speakers, ...)` 过滤，取 `keyword-top-k` 条。
- 两路候选在 `ChunkSearchService` 中按 RRF 融合：`score = Σ 1/(rrf-k + rank)`（rank 从 1 开始），同一 `chunkId` 只保留一条（优先 dense 分支的切片对象），按融合分降序取前 `candidateTopK`（默认 30）条进入 rerank。关键词分支失败时降级为仅向量召回并打 WARN，不阻塞回答。
- 返回 `RetrievedChunk`：`pointId`、`chunkId`、`corpusId`、`chunkIndex`、正文、`tokenCount`、`speakers`、开始/结束时间、`score`（第一阶段召回分：dense 为 Qdrant 余弦相似度，关键词-only 候选为 MySQL 相关度分）。上层再做 rerank、最低分过滤、token 预算、引用和 LLM 生成。
- 单测覆盖默认全库参数、显式参数、旧 `speakers` 过滤、人设范围 OR/AND 过滤表达式、空范围短路、空结果、异常包装、参数校验、RRF 融合、关键词失败降级等。

## rerank 与检索流水线

- Spring AI 2.1 没有内置 rerank 抽象，因此用 Spring `RestClient` 调用硅基流动 `POST {base-url}/rerank`，默认模型 `BAAI/bge-reranker-v2-m3`；`RERANK_API_KEY` 未配置时复用 `EMBEDDING_API_KEY`。
- `SiliconFlowRerankClient` 只把候选切片正文、问题和 `top_n` 发给 rerank API，解析 `results[].index` 与 `relevance_score`，按分数降序返回 `RerankItem`，并校验下标越界、重复 index 和异常 HTTP 状态。
- `ChunkSearchService` 串起混合检索流水线：`ChunkRetrievalService` 向量召回 `candidate-top-k`（默认 30）条 + `KeywordChunkRetrievalService` 关键词召回 `keyword-top-k`（默认 30）条 -> RRF 融合取前 `candidate-top-k` 条 -> 交给 `RerankClient` 精排 -> 过滤掉 `relevance_score < rerank.min_score`（默认 0.2）的候选 -> 最多取 `top-n`（默认 5）条，返回 `RerankedChunk`（保留第一阶段召回分 `chunk.score()`、融合后的粗召回排名 `vectorRank`、rerank 分数与 `rerankRank`，方便评测和引用）。
- 向量召回少而好的候选是 rerank 的前提：全库 rerank 成本过高，rerank 只对少量粗召回候选逐条计算问题与切片的相关性。rerank 失败时当前直接抛 `RerankException`，由上层决定报错还是降级；关键词召回失败时降级为仅向量召回。
- 配置在 `application.yml` 的 `chatqy.rerank` 下：`candidate-top-k: 30`、`top-n: 5`、`min-score: 0.2`、`connect-timeout-ms: 5000`、`read-timeout-ms: 30000`。
- 单测覆盖真实 HTTP 客户端请求/响应、排序、截断、空候选跳过、异常传播、RRF 融合、最低分过滤与参数校验；真实冒烟验证了 Qdrant 粗召回 + MySQL 关键词召回 + rerank API 的完整流水线。

## 上下文组装与回答生成

- `PromptContextBuilder` 按 rerank 排名组装上下文：
  - 同一 `chunkId` 或相同正文只保留一次；正文为空跳过；
  - 最多 `chatqy.context.max-chunks`（默认 5）片，并受 `chatqy.context.max-tokens`（默认 2000）token 预算限制，放不下的切片跳过；
  - 只有最终进入上下文的切片才获得引用编号 `[1]`、`[2]`...，同时生成 `Citation` 列表（切片正文、发言人、起止时间、vector/rerank 分数），供前端引用展开。
- `ChatGenerationService` 串起核心 RAG 链路：`ChunkSearchService`（混合召回 + rerank + 最低分过滤）-> `PromptContextBuilder` -> Spring AI `ChatClient`（DeepSeek `deepseek-chat`）。
- 系统 prompt 约束只依据参考资料回答、不要编造、按 `[编号]` 标注引用、资料不足时明确说明无法确定；上下文为空时直接返回兜底文案，不调用大模型。
- 短期记忆：`ConversationChatService` 在写入当前用户问题之前，从 `chat_message` 读取最近 `chatqy.memory.max-turns * 2` 条消息（`listRecentMessages` 按 id 倒序取再反转回时间正序），只保留正文非空的 user/assistant 消息传给 `AnswerGenerator` 的 5 参重载。`ChatGenerationService` 将其从最新往旧按 `chatqy.memory.max-turns`（默认 6 轮）与 `chatqy.memory.max-tokens`（默认 1200）裁剪，去掉助手旧回答里的 `[n]` 引用标记，格式化为 `【最近对话】\n用户：...\n助手：...` 放在 `【参考资料】` 之前；无历史时不输出该段。系统 prompt 说明最近对话只用于理解上下文和指代，事实依据仍以【参考资料】为准。
- 配置在 `application.yml` 的 `chatqy.memory` 下：`max-turns: 6`、`max-tokens: 1200`。
- 限制：短期记忆只影响生成提示词，不改变检索查询；像“你继续说”这类缺主语的追问，若检索层没有召回上下文，仍会走兜底。需要“检索层问题改写”把追问改写成可独立检索的查询（后续实现）。
- 返回 `ChatAnswer`：回答文本、`citations`、`TokenUsage`（prompt/completion/total）、模型名、耗时、`answered` 标记。没有命中上下文时 `answered=false`、token 用量为 0。
- 配置在 `application.yml` 的 `chatqy.context` 下：`max-tokens: 2000`、`max-chunks: 5`。
- 真实冒烟验证：本地 Qdrant + bge-m3 + bge-reranker-v2-m3 + DeepSeek 全链路返回了带 `[1]` 引用的回答，并拿到真实 token 用量；无命中语料返回兜底回答且未调用大模型。

## 流式输出与会话/聊天记录落库

- `ChatGenerationService.stream(question)` / `stream(personaSender, question, params)` 返回 `Flux<ChatStreamEvent>`（同时提供同步 `answer(...)` 重载）：
  - 先做向量召回、rerank、上下文组装（与同步回答一致）；
  - 无可用上下文时直接推送 `Delta(NO_ANSWER_TEXT)` + `Done(answered=false, usage=0)`，不调用大模型；
  - 有上下文时用 Spring AI `ChatClient.stream().chatResponse()` 接 DeepSeek 流式响应，逐段推送 `Delta`，完整文本、引用、模型名和 token 用量在最后的 `Done` 中返回；
  - `application.yml` 开启 `spring.ai.openai.chat.stream-options.include-usage: true`；真实冒烟确认 DeepSeek 流式响应会返回 usage（未开启或服务端未返回时，用本地 `TokenCounter` 估算并打 WARN 日志）。
- `com.chatqy.conversation` 负责会话与聊天记录持久化：
  - `ConversationRepository` / `JdbcConversationRepository` 用 JdbcTemplate 读写 `conversation`、`chat_message`；
  - `insertUserMessage` 先写用户问题（token 0、无引用），`insertAssistantMessage` 在回答完成后写入正文、`citations` JSON、prompt/completion/total token、模型名和耗时；
  - `setTitleIfBlank` 在首轮提问时把问题（截断到 128 字）写成会话标题；`touchConversation` 更新 `updated_at`；
  - `listMessages` 按 id 顺序读取聊天记录，并把 `citations` JSON 反序列化为 `Citation` 列表。
- `ConversationChatService`：
  - `createConversation(userId, personaMemberId?, title?)` 创建会话：`personaMemberId` 为空表示通用问答；非空时必须存在且已在 `corpus_speaker_member` 中至少配置一条映射，校验通过后把群友名称写入 `persona_sender` 作为快照；
  - `ask(conversationId, question)` 在写入本轮用户消息**之前**加载最近历史并传给 `AnswerGenerator`，同步问答落库后返回 `ChatExchange(conversationId, userMessageId, assistantMessageId, ChatAnswer)`；
  - `stream(conversationId, question)` 同样携带最近历史，返回 `Flux<ConversationStreamEvent>`：`Delta` 转发文本增量，`Done(ChatExchange)` 在回答完成后写入 assistant 消息并返回消息 id；
  - LLM 调用不放在数据库事务里，避免长事务占用连接；如果流式调用失败，不写入 assistant 消息，已落库的 user 消息保留；
  - 供测试替换用的 `AnswerGenerator` 接口由 `ChatGenerationService` 实现；新增 5 参 `answer/stream(..., history)` 默认委托旧 4 参版本以保持兼容。
- 单测覆盖同步/流式生成、引用与 usage、无上下文兜底、流式异常与空回答、usage 本地估算、短期记忆进提示词/剔除引用标记/按轮数裁剪，以及会话创建、标题回填、同步/流式落库、流式失败不写 assistant 消息、多轮提问携带最近历史；真实冒烟（本地 MySQL + Qdrant + bge-m3 + rerank + DeepSeek）验证了多轮问答日志 `历史消息 0 / 2 / 4 条` 递增、流式回答持久化、引用 JSON 读写和 token 用量落库。

## Web API（chat 端核心接口）

除公开接口外，`/api/**` 都需要请求头 `Authorization: Bearer <token>`。当前用户从 token 中解析，普通用户只能访问自己的会话；`/api/manage/**` 仅 `admin` 角色可访问。

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| `POST` | `/api/auth/register` | 注册普通用户，返回 `{token, expiresInSeconds, user}`（201） |
| `POST` | `/api/auth/login` | 登录，返回 `{token, expiresInSeconds, user}` |
| `GET` | `/api/auth/me` | 当前登录用户 |
| `PUT` | `/api/auth/password` | 修改密码 `{oldPassword, newPassword}` |
| `POST` | `/api/conversations` | 创建会话，请求体 `{personaMemberId?, title?}`（不传或 null 表示通用问答；人设不能是未映射群友），返回 201 |
| `GET` | `/api/conversations` | 查询当前用户的会话列表，按 `updated_at` 倒序 |
| `GET/PATCH/DELETE` | `/api/conversations/{id}` | 查询详情 / 重命名 `{title}` / 删除会话（204）；详情返回 `debugEnabled` |
| `PUT` | `/api/conversations/{id}/debug` | **仅管理员**：切换会话级调试开关，请求体 `{enabled: true|false}`，返回 `ConversationResponse`；普通用户返回 `403 FORBIDDEN` |
| `GET` | `/api/conversations/{id}/messages` | 查询会话的全部聊天记录（含引用、token 用量；管理员且消息有调试记录时含 `debugTrace`） |
| `POST` | `/api/conversations/{id}/messages` | 同步问答并落库，请求体 `{question}` |
| `POST` | `/api/conversations/{id}/messages/stream` | SSE 流式问答并落库，请求体 `{question}`，响应 `text/event-stream;charset=UTF-8` |
| `GET` | `/api/members` | chat 端可选虚拟群友目录（仅返回已映射至少一个语料发言人的群友，含 `speakerCount`） |
| `GET` | `/api/corpora`、`/api/corpora/{id}/speakers` | 旧版语料/发言人目录接口（保留兼容；chat 端不再使用） |

登录与初始化：

- 首次启动且没有启用管理员时，`AdminBootstrap` 自动创建引导管理员：用户名 `chatqy.auth.bootstrap-admin-username`（默认 `admin`），密码 `chatqy.auth.bootstrap-admin-password`（默认 `admin123`）；启动日志会打 WARN 提醒修改密码。
- 登录 token 为无状态 HMAC-SHA256 签名串，默认有效期 168 小时（`chatqy.auth.ttl-hours`）；密钥 `chatqy.auth.token-secret` 可用环境变量 `CHATQY_TOKEN_SECRET` 覆盖，生产环境务必修改（至少 16 个字符）。
- 密码使用 JDK `PBKDF2WithHmacSHA256`（120000 次迭代、随机盐）存储，数据库不存明文。
- 未登录或 token 失效返回 `401 UNAUTHORIZED`；普通用户访问管理端返回 `403 FORBIDDEN`；访问不属于自己的会话统一返回 `404 CONVERSATION_NOT_FOUND`。

运行参数与配额：

- config 默认值来自 `application.yml`，`runtime_config` 表可存 `global` 与 `conversation` 两级覆盖，读取优先级为 `conversation > global > yml 默认值`，修改后新请求立即生效（`RuntimeConfigService`）。
- 可配置 key：`rerank.candidate_top_k`、`retrieval.similarity_threshold`、`rerank.top_n`、`rerank.min_score`、`context.max_tokens`、`context.max_chunks`、`quota.user_max_tokens`、`quota.conversation_max_tokens`（后两个为 0 表示不限制；`rerank.min_score` 默认 0.2，设为 0 表示关闭最低分过滤）。
- 问答前按有效参数检查 token 配额，超限返回 `429 TOKEN_QUOTA_EXCEEDED` 且不写入用户消息。
- 会话可绑定 `persona_member_id`（真实群友）与 `persona_sender`（创建时名称快照），生成时既在系统提示中追加“模拟该群友第一人称口吻、仍只依据聊天记录、不得编造”，又把检索范围限定到该群友映射的 `(corpus_id, speaker)` 组合；通用会话不限定范围。人设映射为空时返回空检索结果（兜底回答），不回退全库。
- 群友与映射：`group_member` 存真实群友（名称唯一），`corpus_speaker_member` 以 `(corpus_id, speaker)` 为主键、映射到 `member_id`（按语料区分，避免不同群同名昵称混淆；一个群友可映射多个语料中的多个昵称，一个昵称只对应一个群友）。未映射的发言人昵称不能选为人设；chat 端只展示已至少有一条映射的群友。
- 引用可见性（按角色控制）：普通用户的同步回答、SSE 流式 `delta`/`done` 以及历史消息接口都不返回 `citations`（命中的切片原文、发言人、时间、语料 ID、检索分数），并去掉回答正文中的 `[1]`、`[2]` 引用标记（流式输出会跨 delta 缓冲过滤拆分标记）；前端普通用户也不显示引用 chip、引用展开面板和“点开引用核对原文”的提示。管理员仍有完整引用和标记，方便核对；数据库照常保存完整引用，管理端“数据分析”可查看原始回答与引用数量。

管理端接口（均需 admin）：

- 用户：`GET/POST /api/manage/users`、`PUT/DELETE /api/manage/users/{id}`（可改角色、启用状态、重置密码；不能删除/降级/禁用当前登录管理员，至少保留一个启用管理员）。
- 群友与发言人映射：`GET /api/manage/members`、`POST /api/manage/members`、`PUT/DELETE /api/manage/members/{id}`、`GET /api/manage/members/speakers?corpusId=`、`PUT /api/manage/members/mappings`（`{corpusId, speaker, memberId}`，存在则覆盖）、`DELETE /api/manage/members/mappings?corpusId=&speaker=`。
- 语料：`GET/POST /api/manage/corpora`（POST 为 multipart `file` 上传 Markdown，保存到 `chatqy.storage.source-dir` 默认 `../source` 并导入切片）、`GET /api/manage/corpora/{id}/export`（下载原文件）、`DELETE /api/manage/corpora/{id}`（先删 Qdrant 向量点，再删 MySQL 数据与源文件；语料删除会级联删除其消息、切片与发言人映射，但不会删除已有会话）。
- 向量：`GET .../vector/corpora/{id}/chunks`（分页/状态/关键词过滤）、`GET .../chunk-stats`、`POST .../index?retryFailed=false|true`（后台单线程异步向量化）、`GET .../index/status`、`GET/PUT /api/manage/vector/settings`（HNSW 的 m / ef_construct / ef_search；m、ef_construct 同步更新 Qdrant 集合配置，ef_search 目前仅持久化，受 Spring AI QdrantVectorStore 未暴露查询级参数限制）。
- 参数：`GET /api/manage/configs`、`PUT /api/manage/configs/global`、`PUT/DELETE /api/manage/configs/conversations/{id}`（body 为 `{values: {key: "value"}}`）。
- 评测：`GET/POST/PUT/DELETE /api/manage/evaluation/questions...`（问题与期望切片不再绑定语料）、`POST /api/manage/evaluation/questions/{id}/run`、`POST /api/manage/evaluation/run`（body 可为 `{}` 或 `{questionIds: [...]}`）、`GET /api/manage/evaluation/latest`；在全部语料范围内按 `candidateTopK` 混合召回（dense + 关键词 + RRF）+ rerank 精排 + `rerank.min_score` 过滤计算 hit@k / recall@k / mrr@k（k = 1, 3, 5），并保存参数与检索排名快照。
- 分析：`GET /api/manage/analytics/overview`、`tokens/by-day|by-user|by-model`、`conversations`、`conversations/{id}/messages`。
- 统一错误体为 `{"code":"...","message":"..."}`，包括 `400 VALIDATION_ERROR/BAD_REQUEST/CORPUS_IMPORT_ERROR`、`401/403`、`404`、`413`、`429 TOKEN_QUOTA_EXCEEDED`、`502 QDRANT_ADMIN_ERROR/UPSTREAM_ERROR`、`500 INTERNAL_ERROR`。

SSE 事件格式：

- `event: delta`，`data: {"text":"增量文本"}`；
- `event: done`，`data: ChatExchange`，包含 `conversationId`、`userMessageId`、`assistantMessageId` 和完整 `ChatAnswer`（含 `citations`、`usage`、模型名、耗时；管理员开启 debug 时还含 `debugTrace`，普通用户不含 `citations`/`debugTrace`）；
- `event: error`，`data: {"code":"STREAM_ERROR","message":"..."}`（流式失败）或 `SSE_TIMEOUT`（超时）。

实现细节：

- SSE 数据统一以 UTF-8 字节发送，避免中文乱码；`chatqy.web.sse-timeout-ms` 默认 `180000` ms。
- 客户端断开、超时或错误时会取消上游 `Flux` 订阅，停止继续消耗大模型流；流式失败不写 assistant 消息，已写入的 user 消息保留。
- 流结束后写库使用 `Schedulers.boundedElastic()`，避免在 Reactor/NIO 线程上执行 JDBC。
- `ApiExceptionHandler` 统一返回 `{"code":"...","message":"..."}`：参数校验失败 `400 VALIDATION_ERROR`，参数格式错误 `400 BAD_REQUEST`，会话不存在 `404 CONVERSATION_NOT_FOUND`，检索/rerank/生成等上游失败 `502 UPSTREAM_ERROR`，其他异常 `500 INTERNAL_ERROR`。
- 会话级 debug 模式（仅管理员）：
  - 开关存在 `conversation.debug_enabled`，通过 `PUT /api/conversations/{id}/debug` 切换，作用范围是单个会话；前端在聊天顶部为管理员显示“调试模式：开/关”按钮。
  - 是否真正采集链路由后端同时校验“当前用户是管理员”且“会话已开启 debug”，普通用户即使会话被误设为开启也不会生成或返回 `debugTrace`。
  - 开启后，`ChunkSearchService.searchWithTrace(...)` 返回 `SearchOutcome`（检索结果 + `SearchTrace`），`ChatGenerationService` 在 `DebugTrace` 中组装 `request`（问题、人设、映射范围、历史条数、TopK、阈值、关键词 TopK、RRF K、rerank TopN、最低分、上下文预算）、`retrieval`（`denseCandidates`、`keywordCandidates`、关键词降级信息、`fusedCandidates`、`rerankCandidates`、`finalCandidates`、`contextCandidates`、`skipReason`、耗时）、`prompt`（systemPrompt、contextText、userPrompt、contextTokens、citationCount）、`generation`（模型、prompt/completion/total token、耗时、是否作答）。
  - `debugTrace` 随助手消息以 JSON 写入 `chat_message.debug_trace`，历史消息接口原样返回；前端 `DebugTracePanel.vue` 用可折叠分段展示请求参数、① Dense 召回、② MySQL 关键词召回、③ RRF 融合、④ Rerank 精排、⑤ 最终上下文、⑥ Prompt 与上下文、⑦ 生成结果。
  - 普通用户的所有接口（同步回答、SSE、历史消息）都会通过 `ChatResponseSanitizer` 剥离 `citations` 与 `debugTrace`，与既有“普通用户不显示命中语料”规则一致。
- 单测通过 standalone MockMvc 覆盖了会话创建/列表/详情/消息查询、同步问答、SSE `delta`/`done`/`error` 事件、参数校验和 404 场景，并验证了中文 SSE 编码；真实 HTTP 冒烟（随机端口 + 本地 MySQL/Qdrant + DeepSeek）验证了 SSE 全链路流式输出、消息落库和聊天记录查询。

## chat 前端（frontend/）

- 技术栈：Vue 3 + Vite，无额外 UI 组件库；本地开发通过 Vite 代理把 `/api` 转发到 `http://127.0.0.1:8080`，不需要额外配置 CORS。
- 登录与权限：未登录显示登录/注册页（`AuthView.vue`）；token 存 `localStorage`，刷新页面用 `/api/auth/me` 恢复登录态；401 时自动退出并提示重新登录。普通用户看不到管理后台入口，管理员在侧栏可见“管理后台”。
- chat 端页面：左侧会话栏（账号信息、退出、新建会话、会话列表、刷新）+ 右侧聊天区（标题、“全库知识库”标签、虚拟群友人设标签、重命名/删除、流式回答、引用展开）。所有语料统一检索，新建会话只需选择已映射的虚拟群友（或通用问答），不再选择语料；没有已映射群友时提示管理员到「群友管理」配置。管理员额外可见“调试模式：开/关”按钮；开启后助手消息下方出现可展开的 `Debug 链路` 标签与 7 段式面板，关闭时按钮状态与 `debugEnabled` 同步。
- 聊天交互：流式回答（`fetch` + `ReadableStream` 解析 `delta` / `done` / `error`）、停止生成、首轮提问自动生成标题、回答内 `[1]` 引用和引用 chip 展开原文/发言人/时间/向量分/rerank 分。
- 管理后台（`src/components/manage/`）：
  - `ManageAnalytics.vue`：概览统计、最近评测指标、token 按天/用户/模型、全部用户会话及消息查看；
  - `ManageCorpora.vue`：上传 Markdown 并导入、语料列表与向量化进度、导出原文件、删除语料；
  - `ManageMembers.vue`：真实群友新建/改名/删除；按语料查看全部原始发言人昵称、消息数与映射状态，下拉选择映射到哪个群友或解除映射（未映射的昵称不能作为 chat 人设）；
  - `ManageVectors.vue`：选语料看切片统计、启动/重试异步向量化并轮询状态、切片列表分页/状态/关键词过滤、HNSW 参数编辑；
  - `ManageConfigs.vue`：global 参数表单、会话级 local 覆盖编辑与删除；
  - `ManageEvaluation.vue`：新建/编辑/删除测试问题，可切换语料预览切片并点选期望切片 ID（全库有效），单题运行、全库批量运行，展示最近汇总与逐题指标/检索快照；
  - `ManageUsers.vue`：新建用户、改角色、启用/禁用、重置密码、删除用户。
- 文件说明：`src/App.vue` 管理登录态与会话/消息状态，`src/api/chat.js` 封装 REST、鉴权头与 SSE 解析，`src/components/` 包含 `AuthView`、`Sidebar`、`ChatPanel`、`MessageBubble`、`NewConversationModal`，`src/components/manage/` 为管理后台组件，`src/styles.css` 为整体样式。
- 已验证：`npm run build` 通过；无头 Chrome 完整交互冒烟（管理员登录 -> 群友管理创建群友并映射发言人 -> 返回聊天新建统一知识库会话显示人设标签），控制台无错误。
- 启动方式：先启动后端（见下），再执行：

```powershell
cd frontend
npm install
npm run dev
```

打开 `http://127.0.0.1:5173`，用引导管理员 `admin / admin123` 登录（或先注册一个普通用户）。

## 后端启动

```powershell
cd backend
$env:JAVA_HOME = 'C:\Users\laiju\tools\jdk21\jdk-21.0.13.1+2'
& 'C:\Users\laiju\tools\maven\apache-maven-3.9.16\bin\mvn.cmd' spring-boot:run
```

启动顺序：MySQL 5.7 → Qdrant（gRPC 6334 / HTTP 6333）→ 后端（8080）→ 前端（5173）。

- 当前本地库已导入 `source/` 下三份真实语料（可在「管理后台 → 向量管理」查看进度并继续启动异步向量化），未提交 Git。
- 管理后台上下文：
  - 结构：用户管理（admin/normal 写死权限）、语料管理、群友管理、向量管理、参数管理、测试评测、数据分析。
  - 环境变量/配置项见 `.env.example` 与 `application.yml`（`CHATQY_TOKEN_SECRET`、`CHATQY_ADMIN_USERNAME`、`CHATQY_ADMIN_PASSWORD`、`CHATQY_SOURCE_DIR`、`QDRANT_HTTP_PORT`）。
- 后端测试：`mvn.cmd test` 共 118 个单元测试全部通过（覆盖解析切片、向量/关键词混合召回、人设范围过滤、RRF 融合、rerank 与最低分阈值、上下文与生成、短期记忆、流式会话、会话级 debug 链路采集/权限/脱敏、认证与 token、管理端权限、运行参数、群友映射、评测指标、普通用户引用脱敏等）。
- 本地开发说明：`backend/pom.xml` 的 `java.version` 为 21，IDEA 可直接用 `ChatQyApplication` Debug（无需远程调试）；从旧版本升级到 debug 模式前需先执行 `sql/V6__conversation_debug_trace.sql`。