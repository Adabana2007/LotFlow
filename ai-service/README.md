# LotFlow AI Service

平台 AI 能力服务：结构化任务、平台规则问答（RAG）、只读工具 Agent。
Java 侧只负责业务与任务调度，所有模型调用、prompt、向量检索都在这里。

## 技术栈

| 组件 | 版本 |
|---|---|
| Python | 3.12 |
| FastAPI | 0.165.1 |
| langchain / langgraph | 1.5.2 / 1.2.25 |
| langchain-core | 1.9.x |
| langchain-deepseek / langchain-openai | 1.2.1 / 1.8.6 |
| langchain-milvus / pymilvus | 0.4.0 / 3.0.4 |
| langchain-redis | 0.3.1 |

版本约束来自 PyPI 元数据实测：`langchain 1.5.2` 要求 `langgraph<1.3`，
`langchain-redis 0.3.1` 要求 `Python<3.14`，这两条决定了整体组合。

## 本地运行

```bash
cd ai-service
python -m venv .venv
.venv/Scripts/python.exe -m pip install -e ".[dev]"

cp .env.example .env        # 填入 DEEPSEEK_API_KEY / DASHSCOPE_API_KEY
.venv/Scripts/python.exe -m uvicorn ai_service.main:app --port 8000 --app-dir src
```

用 uv 的话：`uv sync --frozen` 后 `uv run uvicorn ai_service.main:app --port 8000 --app-dir src`。

依赖中间件（与主项目共用）：

```bash
cd deploy/compose && docker compose up -d postgres redis rabbitmq etcd milvus-minio milvus
```

Milvus 首次启动约 40 秒。启动后调用一次索引重建：

```bash
curl -X POST "http://127.0.0.1:8000/v1/ai/admin/knowledge/rebuild?force=true" \
  -H "X-Internal-Token: dev-internal-token"
curl http://127.0.0.1:8000/v1/ai/admin/knowledge/status \
  -H "X-Internal-Token: dev-internal-token"
```

## 接口

| 方法 | 路径 | 说明 |
|---|---|---|
| POST | `/v1/ai/tasks/{capability}` | 5 个结构化能力 |
| POST | `/v1/ai/assistant` | 规则问答 + 只读工具 |
| POST | `/v1/ai/admin/knowledge/rebuild` | 重建索引（异步） |
| GET | `/v1/ai/admin/knowledge/status` | 索引状态 |
| GET | `/health` `/ready` | 健康检查 |

`capability`：`listing-draft`、`review-risk`、`chat-risk`、`seller-analysis`、`dispute-summary`。

所有 `/v1` 接口都需要 `X-Internal-Token`（与 Java 侧 `lotflow.ai.service.internal-token` 一致）。

## 测试

```bash
.venv/Scripts/python.exe -m pytest -q
```

单元测试覆盖 schema 校验、引用回查、能力注册、语料版本计算；
集成测试用 TestClient 覆盖鉴权、信封格式、未知能力与参数错误。

## 已知约束

- 百炼 embedding 单批上限 25 条，`OpenAIEmbeddings(chunk_size=20)` 已压到安全值。
- 百炼不支持 tiktoken 预切分，必须 `check_embedding_ctx_length=False`。
- DeepSeek 不支持 `json_schema` 严格模式，结构化输出走 function calling，
  必须带 `include_raw=True` 才能拿到解析失败的原始内容。
- 工具不直连业务库，统一走 Java `/internal/ai/**` 只读接口。
- 语义缓存按 `corpus_version` 隔离（见 `rag/version.py`），切版本不会命中旧答案。
