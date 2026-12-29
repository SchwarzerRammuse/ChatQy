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