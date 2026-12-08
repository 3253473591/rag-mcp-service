# rag-mcp-service

[![CI](https://github.com/3253473591/rag-mcp-service/actions/workflows/ci.yml/badge.svg)](https://github.com/3253473591/rag-mcp-service/actions/workflows/ci.yml)
[![Eval gate](https://github.com/3253473591/rag-mcp-service/actions/workflows/eval.yml/badge.svg)](https://github.com/3253473591/rag-mcp-service/actions/workflows/eval.yml)

面向企业制度与专业指南场景的 **RAG 检索与 MCP 工具治理服务**（Java 17 / Spring Boot 3.5 + PostgreSQL 16 / `pgvector` + `pg_trgm` + Streamable HTTP MCP + Vue 3）。

核心聚焦：**静态制度文档版本生效期管理 + 并发双路混合检索与超时降级 + MCP 安全治理（JWT `aud`/`exp`、SQL 行级 ACL、Mandate 单次防重放、不可信内容审计）+ 检索/生成双层自动化评测**。

> 完整的 Phase 1–11 演进记录、历史性能实验与验收取舍已归档至开发日志：[docs/devlog.md](docs/devlog.md)。

---

## 架构边界（vs `dsh-caml`）

| 仓库 / 模块 | 核心职责 | 说明 |
|---|---|---|
| **`rag-mcp-service`（本仓库）** | **静态制度文档版本生效期 + MCP 治理** | 制度/指南文档解析与条款切分、生效区间与版本替代（`effective_from` / `effective_to` / `SUPERSEDED` / `asOf`）、并发混合检索与降级、JWT(`aud`/`exp`) + SQL 行级 ACL + Mandate 防重放治理与审计。 |
| **`dsh-caml`（Conflict-Aware Memory Layer）** | **动态事实冲突检测与仲裁** | 会话与长期记忆中的动态事实提取、跨来源冲突裁决与状态演进。 |

两层职责严格切分，本服务不保留无实质逻辑的 `detectConflicts` / `conflicts` 占位字段。

---

## 系统架构

```mermaid
flowchart LR
    U[PDF / DOCX / MD / TXT] --> P[Parser + Heading/Fixed Chunker]
    P --> E[Ollama bge-m3 1024d]
    E --> DB[(PostgreSQL 16<br/>pgvector HNSW + pg_trgm)]

    Q[HTTP /api/v1/search<br/>or MCP /mcp] --> G[JWT aud/exp + No Passthrough<br/>Mandate Anti-Replay + Audit]
    G --> S[Concurrent Hybrid Search]
    S -->|Async Vector Route<br/>timeout -> fallback| DB
    S -->|Async pg_trgm Route| DB
    DB -->|SQL Row-Level ACL<br/>tenant_id + visibility_scope<br/>+ asOf Version Window| R[RRF + Deterministic Rerank<br/>+ AbstainGuard]
    R --> OUT[Citations / Abstain / Degraded Meta]
```

---

## 核心特性

- **版本与生效期治理**：支持 SHA-256 内容幂等、`supersedesDocId` 原子替代与右闭 `effective_to` 收敛、`asOf` 历史回溯与 `includeSuperseded` 三模式；所有版本过滤均在 SQL 层完成，`DRAFT` 永不返回。
- **并发双路混合检索 + 自动降级**：`strategy=hybrid` 下 pgvector 余弦检索与 `pg_trgm` 关键词检索通过有界线程池异步并发执行，带独立超时阈值（`app.search.vector-timeout-ms`）。当向量路超时或 Ollama 异常断开时，自动降级为纯 `pg_trgm` 检索，不返回 503/504，并在响应中标记 `degraded: true` + `degradedReason`，同步打告警日志与 `rag.search.degraded` 指标。
- **确定性重排与拒答门禁**：RRF 融合 + 确定性特征重排（余弦相似度、词项覆盖率、叶子标题匹配、条款结构与短块惩罚）+ `AbstainGuard`（低分 `NO_MATCH` / 灰区高密 `TOO_NOISY` 自动拒答，杜绝空结果无说明）。
- **生产级 MCP 治理（Streamable HTTP `/mcp`）**：
  - **HS256 JWT 鉴权**：强制校验签名、`exp`、`sub` 与 **`aud`（Token Audience）**（`aud` 不匹配返回 HTTP 403 `ERR-MCP_FORBIDDEN`，过期/非法返回 HTTP 401 `ERR-MCP_UNAUTHORIZED`）；网关剥离下游 `Authorization` 头杜绝 Token Passthrough；保留 `MCP_ALLOW_STATIC_TOKEN` 兼容本地开发。
  - **SQL 检索期行级 ACL**：`kb_document` 支持 `tenant_id` 与 `visibility_scope TEXT[]`（GIN 索引），在向量/关键词/页面检索 SQL 与 `get_document` 中强制过滤，越权文档在进入 Top-K 前直接拦截（返回 0 条）。
  - **WorkItem 审批 + Mandate 防重放**：管理员审批只能单调缩小工具/文档/topK 范围；`mandate` 默认 `max_uses=1`（单次消耗，可配置 `1..1000`）并支持 `bound_subject` 主体绑定，通过原子 `UPDATE ... WHERE use_count < max_uses` 防并发与串行重放（`ERR-MANDATE_REPLAY`）。
  - **零原文审计**：`mcp_audit_log` 仅记录参数 SHA-256 与令牌指纹前 12 位，不落盘 query 与文档原文。

---

## 评测与实测指标

### 1. 检索层 CI 门禁（40 条 QA，`asOf=2026-11-09`）

覆盖《国家基层高血压防治管理指南》v2025（17 题）与 v2024 历史版（7 题）、《企业内部控制基本规范》v2026（11 题）及 5 条不可回答题：

| 切分策略 | hit@1 | hit@3 | hit@5 | MRR | p50 | p95 | Errors |
|---|---|---|---|---|---|---|---|
| **`heading`（主检索）** | **0.8286** | **0.9429** | **0.9714** | **0.8819** | 20 ms | 52 ms | 0 |
| `fixed`（对照基线） | 0.6857 | 0.7429 | 0.7429 | 0.7143 | — | — | 0 |

- 复现脚本：[scripts/eval.ps1](scripts/eval.ps1)，报告：[eval/report.md](eval/report.md) / [eval/report.json](eval/report.json)。

### 2. 生成层 Faithfulness 二元评测 + 人工校准（20 题 + 10 题校准）

从 40 条 QA 分层抽样 20 题（[eval/faithfulness-subset.jsonl](eval/faithfulness-subset.jsonl)，含 14 题现行版、2 题 v2024 历史版、4 题拒答/易幻觉陷阱题），使用 `deepseek-chat` 作为生成器与二元是非题（`YES`/`NO` + 摘录引用原文）LLM-as-a-Judge，并与 10 条人工独立标注对比：

| 指标 | 实测结果 | 说明 |
|---|---|---|
| **答案忠实度（Faithfulness）** | **95.0% (19/20)** | 可答题 15/16（捕获 `Q13` 截断引发的药名先验记忆幻觉），拒答题 4/4 |
| **引用准确率（Citation Accuracy）** | **95.0% (19/20)** | 编号与摘录原文一致且无捏造引用 |
| **10 条人工校准 Judge 一致率** | **100.0%（κ = 1.0）** | Faithfulness 与 Citation Accuracy 均 10/10 一致 |

- 复现脚本：[scripts/eval-faithfulness.py](scripts/eval-faithfulness.py)，报告：[eval/faithfulness-report.md](eval/faithfulness-report.md) / [eval/faithfulness-report.json](eval/faithfulness-report.json)，校准集：[eval/faithfulness-human-calibration.json](eval/faithfulness-human-calibration.json)。

### 3. 测试与并发性能

- **自动化测试（`mvn test`）**：**320 tests, 0 failures, 0 errors**（含 Testcontainers `pgvector/pgvector:pg16` 集成测试、MCP 真实 Streamable HTTP 客户端对抗测试、故障注入降级测试）。
- **10 并发 60s 压测（20k chunks）**：Query 批处理与有界并发下三次独立压测 p95 为 **445 / 500 / 469 ms**（<800ms 目标），0 errors（详见 [docs/acceptance/phase6b-report.md](docs/acceptance/phase6b-report.md)）。

---

## 快速开始

### 前置依赖

- JDK 17+（推荐 JDK 21）、Maven 3.9+
- Docker（运行 PostgreSQL 16 + pgvector + pg_trgm）
- [Ollama](https://ollama.com/) 并拉取 `bge-m3`（`ollama pull bge-m3`）
- （可选）Node.js 20+（前端控制台 `web/`）、Python 3.10+（Faithfulness 评测）

### 1. 启动数据库与后端服务

```powershell
docker compose up -d postgres
ollama pull bge-m3
mvn spring-boot:run
```

默认仅监听回环地址 `http://127.0.0.1:8080`，健康检查：`http://127.0.0.1:8080/actuator/health`。

### 2. 灌入样例文档并运行 40 条检索门禁

```powershell
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\scripts\seed-samples.ps1 -BaseUrl http://127.0.0.1:8080
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\scripts\eval.ps1 -AsOf 2026-11-09
```

### 3. 运行全量测试与生成层 Faithfulness 评测

```powershell
# 全量单测 + Testcontainers 集成测试（需 Docker，不依赖 Ollama）
mvn test

# 生成层 20 题 Faithfulness 二元评测（需先启动服务并设置 LLM Key）
$env:DEEPSEEK_API_KEY = "<your-api-key>"
python scripts/eval-faithfulness.py --base-url http://127.0.0.1:8080 --as-of 2026-11-09
```

### 4. 启动前端界面（可选）

```powershell
cd web
npm ci
npm run dev
```

---

## 核心 API 与配置概览

| 类别 | 端点 | 说明 |
|---|---|---|
| 文档管理 | `POST/GET/DELETE /api/v1/documents` | 上传（支持 `tenantId`、`visibilityScope`、`supersedesDocId`、`chunkStrategies`）、列表、详情、删除 |
| 混合检索 | `POST /api/v1/search` | 并发双路 `hybrid`/`vector`/`keyword`、SQL 行级 ACL、版本窗口、RRF+Rerank、拒答与降级元信息 |
| 治理审批 | `POST/GET /api/v1/work-items`、`.../approve`、`.../deny` | 创建申请、管理员（`X-Admin-Token`）单调缩小审批并签发防重放 `Mandate` |
| MCP 端点 | `POST/GET/DELETE /mcp` | Streamable HTTP；支持 JWT（`aud`/`exp`）或本地静态 Bearer；暴露 `search_knowledge`、`get_document` |

常用环境变量（模板见 [.env.example](.env.example)）：

```text
RAG_DB_URL / RAG_DB_USER / RAG_DB_PASSWORD
OLLAMA_BASE_URL / OLLAMA_EMBEDDING_MODEL (默认 bge-m3)
ADMIN_TOKEN                    # WorkItem 审批管理员令牌（空则 fail closed 401）
MCP_JWT_SECRET                 # MCP HS256 JWT 验签密钥
MCP_JWT_AUDIENCE               # 强制校验的 aud（默认 rag-mcp-service）
MCP_JWT_ISSUER                 # 可选 iss 校验
MCP_ALLOW_STATIC_TOKEN         # 本地开发静态 Bearer 开关（默认 true，生产建议 false）
MCP_AUTH_TOKEN                 # 本地开发静态 Bearer 令牌
SEARCH_VECTOR_TIMEOUT_MS       # 混合检索向量路独立超时阈值（默认 1500ms）
SEARCH_KEYWORD_TIMEOUT_MS      # 混合检索关键词路独立超时阈值（默认 2000ms）
SEARCH_VECTOR_FALLBACK_ENABLED # 向量超时/异常是否自动降级 pg_trgm（默认 true）
```

---

## 目录结构

```text
src/main/java/com/lqx/ragmcp/
  api/          # REST 控制器、DTO、统一错误体与 TraceId
  search/       # 并发双路混合检索、SQL 行级 ACL 过滤器、RRF、Rerank、AbstainGuard
  mcp/          # Streamable HTTP MCP、JWT 验签与去透传过滤器、Mandate 执行与审计
  governance/   # WorkItem / Approval / Mandate 领域策略与原子防重放仓储
  document/     # 文档上传编排、版本替代与幂等仓储
  chunk/        # HeadingAware / FixedWindow 切分器与 Token 计数
  parse/        # PDF（双栏重排）/ DOCX / Markdown / TXT 解析
  embedding/    # Ollama bge-m3 批量/缓存/重试封装
  page/ & wiki/ # Phase 10/11 页面聚合与 LLM Wiki 编译实验分支
src/main/resources/db/migration/
  V1..V5        # Flyway 数据库迁移（V5 新增行级 ACL 与 Mandate 防重放列）
eval/           # 40 条检索 QA 集、20 条 Faithfulness 抽样集、人工校准集与评测报告
scripts/        # seed-samples / eval / eval-faithfulness / perf 脚本
web/            # Vue 3 + Vite 检索与文档管理前端
docs/           # API 契约、数据模型、阶段验收报告与完整开发日志（docs/devlog.md）
```
