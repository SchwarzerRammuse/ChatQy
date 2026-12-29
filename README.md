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
- [ ] 向量化与 Qdrant 入库（`chunk` 写入向量、`qdrant_point_id` 回填）
- [ ] 检索、rerank、引用与流式问答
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

或在 MySQL 客户端中执行 `sql/V1__init_schema.sql`。

## 后端启动

```powershell
cd backend
$env:JAVA_HOME = 'C:\Users\laiju\tools\jdk25\jdk-25.0.2'
& 'C:\Users\laiju\tools\maven\apache-maven-3.9.16\bin\mvn.cmd' spring-boot:run
```