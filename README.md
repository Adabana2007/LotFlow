# LotFlow

**智能实时竞拍与担保交易平台**

## 项目简介

LotFlow 面向高价值消费品与收藏级好物的在线交易，通过 **实时拍卖 → 24 小时限时秒杀 → 一口价商城** 三渠道阶梯售卖机制，帮助卖家先通过公开竞价冲高溢价，未拍出时平滑衔接限时秒杀与商城直购实现高效变现；同时为买家提供实拍核验、平台资金担保、出局保证金秒退与 AI 交易顾问服务。

本仓库包含全栈三端源码与编排配置：Java 后端负责交易状态机、并发锁与幂等控制、不可变资金账本与权限审计；Python AI 服务负责流式多轮对话、混合检索重排与异步结构化辅助任务；Vue 前端提供面向普通消费者的商品发现、实时竞拍、个人中心、AI 顾问以及运营治理后台。

## 核心能力

- **账号与安全**：手机号/用户名登录、JWT 访问令牌与 Redis 刷新会话轮换、BCrypt 密码存储、TOTP 双重验证、多端设备会话管理、角色权限隔离与管理员引导初始化。
- **发布审核与八大通用类目**：覆盖手机电脑、数码影音、潮玩卡牌、鞋服箱包、腕表配饰、家居家电、运动乐器、艺术藏品等通用类目；支持乐观锁草稿编辑、一次性票据多图上传（魔数与 SHA-256 校验）、规则硬校验 + AI 风险初筛 + 人工终审，以及低风险信用卖家自动过审排期。
- **实时拍卖与防抢拍**：行锁与幂等出价、阶梯加价校验、买卖双方保证金冻结与超越即时退还、结拍前两分钟出价自动顺延、STOMP over WebSocket 实时推价。
- **三渠道阶梯售卖与秒杀**：支持自动衔接或 24 小时卖家人工决策，未拍出商品依次进入 24 小时限时秒杀（Redis Lua 单件库存预占 + 15 分钟锁单回收）与一口价商城直购。
- **资金担保与订单售后**：账户余额与平台托管专户、只追加不可变资金账本、全平台财务对账、担保支付、物流发货与收货状态机、违约保证金赔付、第二高候补顺延要约与售后争议裁决。
- **买卖私信与安全风控**：商品级私信会话、单调消息序号与未读游标、WebSocket 实时送达，以及针对站外转账与联系方式导流的异步风控标记和人工复核。
- **AI 交易顾问与辅助能力**：基于 LangGraph 的多轮状态机与上下文指代改写、SSE 流式输出、Milvus 混合检索（Dense + BM25 + RRF）叠加 `qwen3-rerank` 精排与可点击规则溯源、关键操作人工确认闭环，以及发布文案建议、单品售价经营分析与售后证据摘要的持久化查询。
- **运营治理与可观测**：商品审核队列、聊天风险与争议仲裁、用户信用管理、库存诊断、14 日成交趋势与财务对账、知识库在线上传与检索对比调试、AI 成本审计及 OpenTelemetry 全链路追踪。

## 技术栈

| 组件 | 版本 |
| --- | --- |
| Java | 21 |
| Spring Boot | 4.1.1 |
| Spring Security / OAuth2 Resource Server | Spring Boot 4.1.1 管理 |
| MyBatis-Plus | 3.5.17 |
| PostgreSQL | 18.6 |
| Flyway | Spring Boot 4.1.1 管理 |
| Redis | 8.10.2 |
| RabbitMQ | 4.3.6 |
| ShedLock | 6.3.0 |
| SpringDoc OpenAPI | 3.0.0 |
| Python | 3.13 |
| FastAPI | 0.165.1 |
| LangGraph / LangChain | 1.2.25 / 1.5.2 |
| Milvus | 3.0.3 |
| Vue / TypeScript | 3.5.44 / 6.0 |
| Tailwind CSS / Element Plus | 4.3.5 / 2.14.7 |
| Vite / Pinia / ECharts | 7.3.7 / 3.0.4 / 6.1.0 |
| OpenTelemetry | 全链路追踪（Java / Python） |

## 系统架构

```mermaid
flowchart LR
    WEB["Vue 3 前端 / Nginx"] <-->|REST /api/v1 & SSE| JAVA["Spring Boot 后端"]
    WEB <-->|STOMP /ws| JAVA

    JAVA --> PG[("PostgreSQL 18")]
    JAVA --> REDIS[("Redis 8")]
    JAVA --> MQ[("RabbitMQ 4")]
    JAVA --> MEDIA["本地媒体存储"]
    JAVA <-->|HTTP & SSE /v1/ai| AI["FastAPI + LangGraph AI 服务"]

    AI --> MILVUS[("Milvus 3 混合索引")]
    AI --> REDIS
    AI --> LLM["DeepSeek / DashScope API"]
    AI -->|只读内部接口 /internal| JAVA
```

前端通过 `/api/v1` 调用交易接口，通过 `/ws` 建立一次性票据鉴权的 STOMP 长连接接收实时出价与站内私信，通过 `/api/v1/ai/assistant/stream` 消费流式 AI 顾问回复。交易状态变更与异步任务通过本地事务发件箱（Outbox）经 RabbitMQ 投递；超时结算与渠道流转由 ShedLock 保证集群单实例执行。AI 服务不直接修改业务数据库，所有写操作均经用户本人确认后由 Java 业务事务执行。

## 代码结构

```text
LotFlow/
├── backend/
│   ├── src/main/java/com/lotflow/
│   │   ├── ai            AI 客户端、结构化契约与审核策略
│   │   ├── common        统一异常、金额规则、幂等与分页模型
│   │   ├── config        安全、Redis、MQ、ShedLock 与媒体配置
│   │   ├── controller    REST 与内部回调接口
│   │   ├── dto / vo      请求与响应模型
│   │   ├── entity        数据库实体与领域枚举
│   │   ├── mapper        MyBatis-Plus 与 XML 持久化查询
│   │   ├── messaging     Outbox 中继与 RabbitMQ 消费者
│   │   ├── security      JWT、活跃账号校验与限流过滤器
│   │   ├── service       业务接口与实现
│   │   ├── task          交易超时与渠道流转定时补偿任务
│   │   └── websocket     STOMP 握手鉴权与实时广播
│   ├── src/main/resources/
│   │   ├── application.yml
│   │   ├── db/migration  Flyway 增量迁移脚本
│   │   └── mapper        MyBatis XML 映射文件
│   ├── src/test          JUnit 5 + Testcontainers + WireMock 集成测试
│   ├── Dockerfile
│   └── pom.xml
├── ai-service/
│   ├── src/ai_service/
│   │   ├── agent         LangGraph 多轮状态机、引用抽取与工具
│   │   ├── api/v1        任务、流式助手与知识库管理接口
│   │   ├── chains        结构化能力编排
│   │   ├── clients       Java 内部接口与重排客户端
│   │   ├── core          配置、鉴权、语义缓存与链路追踪
│   │   ├── mcp_server    只读 MCP 工具服务
│   │   ├── rag           Milvus 混合索引构建与检索重排
│   │   └── schemas       Pydantic 请求/响应模型
│   ├── knowledge         平台规则与违禁品风控知识库文档
│   ├── tests             单元测试、接口测试与检索评测集
│   ├── Dockerfile
│   └── pyproject.toml
├── web/
│   ├── src/
│   │   ├── api           HTTP 与 POST SSE 流式客户端
│   │   ├── components    商品卡片、状态标签、倒计时与导航组件
│   │   ├── composables   STOMP 实时订阅与公共逻辑
│   │   ├── layouts       公开市场、个人中心与运营后台布局
│   │   ├── router        路由与权限守卫
│   │   ├── stores        认证状态管理
│   │   ├── types         接口与视图类型定义
│   │   ├── utils         金额/时间/分类格式化、Markdown 渲染与上传工具
│   │   └── views         首页、拍卖/秒杀/商城、个人中心、AI 顾问与后台页面
│   ├── Dockerfile
│   ├── nginx.conf
│   └── package.json
├── deploy/compose/
│   ├── docker-compose.yml
│   ├── .env.example
│   └── redis/redis.conf
├── docs/images/          README 运行截图
└── .github/workflows/ci.yml
```

## 运行截图

以下截图来自项目本地实际联调环境，页面中的商品、出价、余额及对话均为演示数据。

### 商品发现、秒杀与实时竞拍

<table>
  <tr>
    <td width="50%" align="center"><img src="docs/images/home-market.png" alt="首页焦点拍品、限时秒杀与热拍楼层" width="100%" /><br /><sub>首页焦点拍品、24h 秒杀与热拍楼层</sub></td>
    <td width="50%" align="center"><img src="docs/images/seckill-channel.png" alt="24h 限时秒杀频道与八大通用分类筛选" width="100%" /><br /><sub>24h 限时秒杀与八大通用分类筛选</sub></td>
  </tr>
  <tr>
    <td width="50%" align="center"><img src="docs/images/auction-detail.png" alt="实时竞拍详情页、出价面板与卖家信用名片" width="100%" /><br /><sub>实时竞拍详情、出价面板与卖家信用名片</sub></td>
    <td width="50%" align="center"><img src="docs/images/ai-assistant.png" alt="AI 交易顾问流式问答与规则溯源抽屉" width="100%" /><br /><sub>AI 交易顾问流式问答与规则溯源</sub></td>
  </tr>
</table>

### 个人中心与运营治理

<table>
  <tr>
    <td width="50%" align="center"><img src="docs/images/workspace-seller.png" alt="个人中心、账户余额与待处理提醒" width="100%" /><br /><sub>个人中心、账户余额与在售管理</sub></td>
    <td width="50%" align="center"><img src="docs/images/admin-overview.png" alt="运营总览、14 日成交趋势与人工治理队列" width="100%" /><br /><sub>运营总览、14 日成交趋势与治理队列</sub></td>
  </tr>
</table>

## 本地运行

### 环境要求

- JDK 21、Maven 3.9+
- Python 3.13、`uv`（或 Docker）
- Node.js 22+
- Docker Desktop（用于启动 PostgreSQL、Redis、RabbitMQ、Milvus）

### 1. 获取代码

```powershell
git clone https://github.com/Adabana2007/LotFlow.git
cd LotFlow
```

### 2. 启动基础中间件

复制环境变量模板并填写密钥后，启动数据库、缓存、消息队列和向量库：

```powershell
Copy-Item deploy/compose/.env.example deploy/compose/.env
cd deploy/compose
docker compose up -d postgres redis rabbitmq etcd milvus-minio milvus
```

PostgreSQL 启动后，Java 后端会在首次启动时自动通过 Flyway 执行 `backend/src/main/resources/db/migration` 下的建表迁移。

### 3. 启动 AI 服务

复制 `ai-service/.env.example` 为 `ai-service/.env`，填入 `DEEPSEEK_API_KEY`、`DASHSCOPE_API_KEY` 以及与后端一致的内部令牌，然后启动服务（默认监听 `8000` 端口）：

```powershell
cd ai-service
uv sync
uv run uvicorn ai_service.main:app --host 0.0.0.0 --port 8000
```

也可以直接通过 Docker Compose 启动 `ai-service` 容器：

```powershell
cd deploy/compose
docker compose --profile fullstack up -d --build ai-service
```

### 4. 启动 Java 后端

PowerShell 示例：

```powershell
cd backend
$env:DB_URL = "jdbc:postgresql://localhost:5432/lotflow"
$env:DB_USERNAME = "root"
$env:DB_PASSWORD = "your-db-password"
$env:REDIS_USERNAME = "root"
$env:REDIS_PASSWORD = "your-redis-password"
$env:RABBITMQ_USERNAME = "root"
$env:RABBITMQ_PASSWORD = "your-mq-password"
$env:JWT_SECRET = "replace-with-a-long-random-secret"
$env:AI_INTERNAL_TOKEN = "same-internal-token-as-ai-service"
$env:ADMIN_PHONE = "13900000001"
$env:ADMIN_PASSWORD = "your-admin-password"
$env:WALLET_RECHARGE_ENABLED = "true"
mvn spring-boot:run
```

服务默认监听 `8080` 端口，OpenAPI 文档地址为 `http://localhost:8080/swagger-ui.html`。

### 5. 启动前端

```powershell
cd web
npm install
npm run dev
```

默认访问地址：

```text
http://localhost:5173/
```

### 容器化全栈启动（可选）

```powershell
cd deploy/compose
docker compose --profile fullstack up -d --build
```

启动后 Nginx 前端默认监听 `80` 端口（可通过 `WEB_HOST_PORT` 调整），自动代理 `/api/` 与 `/ws`。

## 主要配置

| 环境变量 | 默认值 | 说明 |
| --- | --- | --- |
| `DB_URL` | `jdbc:postgresql://localhost:5432/lotflow` | PostgreSQL 连接地址 |
| `DB_USERNAME` / `DB_PASSWORD` | `root` / `1234` | 数据库认证凭据 |
| `REDIS_HOST` / `REDIS_PORT` | `localhost` / `6379` | Redis 地址与端口 |
| `REDIS_USERNAME` / `REDIS_PASSWORD` | `root` / `1234` | Redis ACL 认证凭据 |
| `RABBITMQ_HOST` / `RABBITMQ_PORT` | `localhost` / `5672` | RabbitMQ 地址与端口 |
| `JWT_SECRET` | 本地默认开发值 | JWT 签名密钥，生产环境必须替换为强随机值 |
| `LOTFLOW_TOTP_ENCRYPTION_SECRET` | 本地默认开发值 | 双重验证密钥加密种子 |
| `ADMIN_PHONE` / `ADMIN_PASSWORD` | 空 | 首次启动自动引导初始化管理员账号 |
| `WALLET_RECHARGE_ENABLED` | `false` | 是否开启演示环境余额充值接口 |
| `MEDIA_ROOT` | `../data/media` | 商品图片与头像本地存储目录 |
| `AI_SERVICE_BASE_URL` | `http://localhost:8000` | Python AI 服务地址 |
| `AI_INTERNAL_TOKEN` / `LOTFLOW_INTERNAL_TOKEN` | `dev-internal-token` | Java 与 AI 服务双向内部调用共享令牌 |
| `DEEPSEEK_API_KEY` | 空 | DeepSeek 对话与结构化推理模型密钥 |
| `DASHSCOPE_API_KEY` | 空 | DashScope 向量化与 `qwen3-rerank` 重排密钥 |
| `MILVUS_URI` | `http://localhost:19530` | Milvus 向量服务地址 |

## 接口概览

| 模块 | 前缀 | 示例 |
| --- | --- | --- |
| 认证与用户 | `/api/v1/auth`、`/api/v1/users` | `/api/v1/auth/tokens`、`/api/v1/users/me`、`/api/v1/users/me/todos` |
| 商品与检索 | `/api/v1/listings`、`/api/v1/search` | `/api/v1/listings`、`/api/v1/listings/{id}/submissions`、`/api/v1/search/listings` |
| 媒体图片 | `/api/v1/media` | `/api/v1/media/uploads/{ticket}`、`/api/v1/media/listings/{listingId}/images/{imageId}` |
| 拍卖与出价 | `/api/v1/auctions` | `/api/v1/auctions`、`/api/v1/auctions/{id}/bids`、`/api/v1/listings/{id}/auction` |
| 秒杀与商城 | `/api/v1/seckill`、`/api/v1/shop` | `/api/v1/seckill/{id}/orders`、`/api/v1/shop/{id}/orders` |
| 订单与售后 | `/api/v1/orders`、`/api/v1/disputes` | `/api/v1/orders/{id}/payments`、`/api/v1/orders/{id}/shipments`、`/api/v1/orders/{id}/disputes` |
| 余额与账单 | `/api/v1/wallet` | `/api/v1/wallet`、`/api/v1/wallet/recharges`、`/api/v1/wallet/transactions` |
| 买卖私信 | `/api/v1/conversations` | `/api/v1/conversations`、`/api/v1/conversations/{id}/messages` |
| AI 顾问与任务 | `/api/v1/ai` | `/api/v1/ai/assistant/stream`、`/api/v1/ai/seller-analyses`、`/api/v1/ai/tasks/{id}` |
| 运营后台 | `/api/v1/admin` | `/api/v1/admin/review-tasks`、`/api/v1/admin/reports`、`/api/v1/admin/finance/reconciliation` |
| 实时通道 | `/ws` | `/ws`（STOMP 订阅 `/topic/auctions/{id}`、`/topic/conversations/{id}`） |

## License

本项目采用 MIT License。
