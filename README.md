# ChatQy

群聊 RAG 知识库与群友模拟器（实战学习项目）。

技术栈：Java 25 + Spring Boot 4.2 + Spring AI 2.1 + MySQL 5.7 + Qdrant + Vue 3。

## 目录结构

```text
ChatQy/
├── backend/       # Spring Boot 后端
├── frontend/      # Vue 3 前端（后续阶段创建）
├── sql/           # MySQL 建表脚本
├── docs/          # 设计/学习笔记（后续补充）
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
- [x] 向量召回服务（Spring AI `SearchRequest` + `FilterExpressionBuilder`，支持 `topK`、相似度阈值、`corpus_id` 过滤、可选 `speakers` 过滤；已验证真实 Qdrant 检索与结果映射）
- [x] rerank 精排流水线（`ChunkSearchService`：粗召回 30 条 -> `BAAI/bge-reranker-v2-m3` 精排 -> 取 top 5；已验证真实 Qdrant + rerank API）
- [x] 上下文组装与 RAG 回答（`PromptContextBuilder`：去重、引用编号、上下文 token 预算；`ChatGenerationService`：Spring AI `ChatClient` 调 DeepSeek 生成带引用回答并返回 token 用量；已验证真实全链路）
- [ ] 流式输出、会话/聊天记录落库与接口
- [ ] 登录、会话历史与 Vue 3 前端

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

```bash
mysql -u root -p < sql/V1__init_schema.sql
```

已有旧库（`chunk.qdrant_point_id` 还是 `BIGINT`）时，额外执行一次 `sql/V2__qdrant_point_id_uuid.sql`。

## Qdrant 与向量化

- 使用 Spring AI 的 OpenAI 兼容 `EmbeddingModel` 调用硅基流动 `BAAI/bge-m3`（1024 维）；向量库使用 Spring AI 的 `QdrantVectorStore`。
- Spring AI 通过 Qdrant **gRPC 端口 6334** 连接（HTTP 6333 不用于向量读写），collection 默认 `chatqy_chunks`，Cosine 距离，1024 维；启动后端前需要先启动本地 Qdrant。
- `QdrantVectorStore` 要求 `Document.id` 是 UUID，因此 `chunk.qdrant_point_id` 存 `CHAR(36)`，由 `chunk.id` 生成确定性 UUID v3：重试时覆盖同一个点，不会产生重复向量。
- Qdrant payload 字段：`text`（切片正文）、`chunk_id`、`corpus_id`、`chunk_index`、`token_count`、`speakers`、`start_ts`、`end_ts`（Asia/Shanghai epoch 秒）。
- 注意：Spring AI 的 Qdrant payload 转换会保留 `Integer` 数值，把 `Long` 转成字符串；需要做数值过滤的字段在 metadata 中都使用 `int`。
- `ChunkVectorIndexService` 按 `chatqy.indexing.batch-size` 分批处理 pending 切片；单批失败会标记 `failed`，可用 `retryFailed(corpusId)` 重置并重试。

## 向量召回

- `ChunkRetrievalService` 封装 Spring AI `VectorStore.similaritySearch(SearchRequest)`，默认参数在 `chatqy.retrieval`：`top-k: 10`、`similarity-threshold: 0.0`。
- `SearchRequest.query` 会由 Spring AI 调用 `EmbeddingModel` 向量化；`topK` 和 `similarityThreshold` 会传给 Qdrant，阈值按余弦相似度（越高越相近）生效，因为 `QdrantVectorStore` 把 `similarityThreshold` 直接设置为 Qdrant 的 `scoreThreshold`。
- 过滤条件用 `FilterExpressionBuilder` 构造：必须限定 `corpus_id`（`metadata` 中存为 `int`，与 Qdrant 数值过滤匹配）；可选 `speakers` 过滤，支持切片内包含指定发言人的切片。
- 返回 `RetrievedChunk`：`pointId`、`chunkId`、`corpusId`、`chunkIndex`、正文、`tokenCount`、`speakers`、开始/结束时间、`score`（Qdrant 返回的余弦相似度）。上层后续再做 rerank、token 预算、引用和 LLM 生成。
- 单测覆盖默认参数、显式参数、speaker 过滤表达式、空结果、异常包装和参数校验；真实 Qdrant 冒烟验证了 `corpus_id` 过滤、`speakers` 过滤、高分阈值过滤与分数/元数据映射。

## rerank 与检索流水线

- Spring AI 2.1 没有内置 rerank 抽象，因此用 Spring `RestClient` 调用硅基流动 `POST {base-url}/rerank`，默认模型 `BAAI/bge-reranker-v2-m3`；`RERANK_API_KEY` 未配置时复用 `EMBEDDING_API_KEY`。
- `SiliconFlowRerankClient` 只把候选切片正文、问题和 `top_n` 发给 rerank API，解析 `results[].index` 与 `relevance_score`，按分数降序返回 `RerankItem`，并校验下标越界、重复 index 和异常 HTTP 状态。
- `ChunkSearchService` 串起两阶段检索：`ChunkRetrievalService` 先用向量粗召回 `candidate-top-k`（默认 30）条，再把候选交给 `RerankClient` 精排，最后取 `top-n`（默认 5）条，返回 `RerankedChunk`（保留向量分数 `chunk.score()`、原向量排名 `vectorRank`、rerank 分数与 `rerankRank`，方便评测和引用）。
- 向量召回少而好的候选是 rerank 的前提：全库 rerank 成本过高，rerank 只对少量粗召回候选逐条计算问题与切片的相关性。rerank 失败时当前直接抛 `RerankException`，由上层决定报错还是降级。
- 配置在 `application.yml` 的 `chatqy.rerank` 下：`candidate-top-k: 30`、`top-n: 5`、`connect-timeout-ms: 5000`、`read-timeout-ms: 30000`。
- 单测覆盖真实 HTTP 客户端请求/响应、排序、截断、空候选跳过、异常传播与参数校验；真实冒烟验证了 Qdrant 粗召回 + rerank API 的完整流水线。

## 上下文组装与回答生成

- `PromptContextBuilder` 按 rerank 排名组装上下文：
  - 同一 `chunkId` 或相同正文只保留一次；正文为空跳过；
  - 最多 `chatqy.context.max-chunks`（默认 5）片，并受 `chatqy.context.max-tokens`（默认 2000）token 预算限制，放不下的切片跳过；
  - 只有最终进入上下文的切片才获得引用编号 `[1]`、`[2]`...，同时生成 `Citation` 列表（切片正文、发言人、起止时间、vector/rerank 分数），供前端引用展开。
- `ChatGenerationService` 串起核心 RAG 链路：`ChunkSearchService`（向量粗召回 + rerank）-> `PromptContextBuilder` -> Spring AI `ChatClient`（DeepSeek `deepseek-chat`）。
- 系统 prompt 约束只依据参考资料回答、不要编造、按 `[编号]` 标注引用、资料不足时明确说明无法确定；上下文为空时直接返回兜底文案，不调用大模型。
- 返回 `ChatAnswer`：回答文本、`citations`、`TokenUsage`（prompt/completion/total）、模型名、耗时、`answered` 标记。没有命中上下文时 `answered=false`、token 用量为 0。
- 配置在 `application.yml` 的 `chatqy.context` 下：`max-tokens: 2000`、`max-chunks: 5`。
- 真实冒烟验证：本地 Qdrant + bge-m3 + bge-reranker-v2-m3 + DeepSeek 全链路返回了带 `[1]` 引用的回答，并拿到真实 token 用量；无命中语料返回兜底回答且未调用大模型。

## 流式输出与会话/聊天记录落库

- `ChatGenerationService.stream(corpusId, question)` 返回 `Flux<ChatStreamEvent>`：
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
  - `createConversation(userId, corpusId, personaSender, title)` 创建会话；
  - `ask(conversationId, question)` 同步问答并落库，返回 `ChatExchange(conversationId, userMessageId, assistantMessageId, ChatAnswer)`；
  - `stream(conversationId, question)` 返回 `Flux<ConversationStreamEvent>`：`Delta` 转发文本增量，`Done(ChatExchange)` 在回答完成后写入 assistant 消息并返回消息 id；
  - LLM 调用不放在数据库事务里，避免长事务占用连接；如果流式调用失败，不写入 assistant 消息，已落库的 user 消息保留；
  - 供测试替换用的 `AnswerGenerator` 接口由 `ChatGenerationService` 实现。
- 单测覆盖同步/流式生成、引用与 usage、无上下文兜底、流式异常与空回答、usage 本地估算，以及会话创建、标题回填、同步/流式落库、流式失败不写 assistant 消息；真实冒烟（本地 MySQL + Qdrant + bge-m3 + rerank + DeepSeek）验证了流式回答持久化、引用 JSON 读写和 token 用量落库。

## Web API（chat 端核心接口）

当前阶段尚未接入登录/权限校验，接口直接接收 `userId`、`conversationId`；后续登录完成后改为从登录态取当前用户并校验会话归属。

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| `POST` | `/api/conversations` | 创建会话，请求体 `{userId, corpusId, personaSender?, title?}`，返回 201 和会话信息 |
| `GET` | `/api/conversations?userId=...` | 查询某用户的会话列表，按 `updated_at` 倒序 |
| `GET` | `/api/conversations/{conversationId}` | 查询会话详情 |
| `GET` | `/api/conversations/{conversationId}/messages` | 查询会话的全部聊天记录（含引用与 token 用量） |
| `POST` | `/api/conversations/{conversationId}/messages` | 同步问答并落库，请求体 `{question}`，返回 `ChatExchange` |
| `POST` | `/api/conversations/{conversationId}/messages/stream` | SSE 流式问答并落库，请求体 `{question}`，响应 `text/event-stream;charset=UTF-8` |

SSE 事件格式：

- `event: delta`，`data: {"text":"增量文本"}`；
- `event: done`，`data: ChatExchange`，包含 `conversationId`、`userMessageId`、`assistantMessageId` 和完整 `ChatAnswer`（含 `citations`、`usage`、模型名、耗时）；
- `event: error`，`data: {"code":"STREAM_ERROR","message":"..."}`（流式失败）或 `SSE_TIMEOUT`（超时）。

实现细节：

- SSE 数据统一以 UTF-8 字节发送，避免中文乱码；`chatqy.web.sse-timeout-ms` 默认 `180000` ms。
- 客户端断开、超时或错误时会取消上游 `Flux` 订阅，停止继续消耗大模型流；流式失败不写 assistant 消息，已写入的 user 消息保留。
- 流结束后写库使用 `Schedulers.boundedElastic()`，避免在 Reactor/NIO 线程上执行 JDBC。
- `ApiExceptionHandler` 统一返回 `{"code":"...","message":"..."}`：参数校验失败 `400 VALIDATION_ERROR`，参数格式错误 `400 BAD_REQUEST`，会话不存在 `404 CONVERSATION_NOT_FOUND`，检索/rerank/生成等上游失败 `502 UPSTREAM_ERROR`，其他异常 `500 INTERNAL_ERROR`。
- 单测通过 standalone MockMvc 覆盖了会话创建/列表/详情/消息查询、同步问答、SSE `delta`/`done`/`error` 事件、参数校验和 404 场景，并验证了中文 SSE 编码；真实 HTTP 冒烟（随机端口 + 本地 MySQL/Qdrant + DeepSeek）验证了 SSE 全链路流式输出、消息落库和聊天记录查询。

## chat 前端（frontend/）

- 技术栈：Vue 3 + Vite，无额外 UI 组件库；本地开发通过 Vite 代理把 `/api` 转发到 `http://127.0.0.1:8080`，不需要额外配置 CORS。
- 页面结构：左侧会话栏（本地开发用户 ID、会话列表、新建会话）+ 右侧聊天区（会话标题、虚拟群友标签、消息流、引用展开、输入框）。
- 已实现交互：
  - 新建会话弹窗：填写用户 ID、语料 ID、虚拟群友（可选）、标题（可选）；用户 ID 和语料 ID 会记到 `localStorage`，登录功能接入前先手动填写；
  - 会话列表与切换：按 `userId` 加载会话，切换会话时并行拉取详情和聊天记录；首轮提问后自动刷新标题和列表顺序；
  - 流式问答：用 `fetch` + `ReadableStream` 解析 POST SSE（`delta` / `done` / `error` 事件），逐段显示回答，完成后展示引用、模型、token 用量和耗时；
  - 停止生成：通过 `AbortController` 中断请求，并重新拉取服务端已落库的消息；
  - 引用展开：回答中的 `[1]`、`[2]` 内联标记和下方引用 chip 均可点击，展开原文、发言人、时间范围、向量分、rerank 分和切片 ID；
  - 异常处理：接口错误、SSE 错误事件、网络断开、空响应都有页内提示；中文 SSE 以 UTF-8 正常显示。
- 文件说明：`src/App.vue` 管理会话/消息状态与发送流程，`src/api/chat.js` 封装 REST 与 SSE 解析，`src/components/` 为 `Sidebar`、`ChatPanel`、`MessageBubble`、`NewConversationModal` 四个组件，`src/styles.css` 为整体样式。
- 已验证：`npm run build` 通过；无头 Chrome 对前端做了完整交互冒烟（新建会话 -> 发送问题 -> 流式回答 -> 引用展开 -> 切换用户刷新会话），控制台无错误；Vite `/api` 代理已联调真实后端 `/api/health`。
- 启动方式：先启动后端（见下），再执行：

```powershell
cd frontend
npm install
npm run dev
```

打开 `http://127.0.0.1:5173`。当前登录/注册尚未接入，会话归属通过左侧“本地开发用户 ID”和新建会话弹窗里的用户 ID 手动指定。

## 后端启动

```powershell
cd backend
$env:JAVA_HOME = 'C:\Users\laiju\tools\jdk25\jdk-25.0.2'
& 'C:\Users\laiju\tools\maven\apache-maven-3.9.16\bin\mvn.cmd' spring-boot:run
```