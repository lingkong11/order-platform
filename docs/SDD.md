# SDD 规范 · 用 OpenSpec 管理设计与变更

> SDD = Spec-Driven Development（规格驱动开发）。
> 本仓库使用 [OpenSpec](https://github.com/Fission-AI/OpenSpec)（v2.x）的目录约定，把「为什么做 → 改什么 → 怎么设计 → 拆成什么任务 → 最终改了什么」全部放进 `openspec/`，和代码一起走 git。
>
> 目的：**仓库拉到任何一台电脑、换任何 AI 工具 / 任何人，都能先读懂「系统现在是什么行为、有哪些变更在进行、历史上为什么这么定」，再动手。**

---

## 1. 为什么用 SDD（而不是只写 README / 聊天记录）

| 问题 | 只靠聊天/口头 | SDD（openspec/） |
| --- | --- | --- |
| 换 Agent 工具（Claude Code / Codex / Cursor…） | 上下文丢失，重新问一遍 | 读 `AGENTS.md` + `openspec/` 即可接上 |
| 团队成员问「下单为什么这么设计」 | 翻不到、靠记性 | `specs/`（现在行为）+ `changes/archive/`（历史决策） |
| 改需求时漏改边界 | 改完才发现漏了失败分支 | 每条需求带**场景**（正常 / 失败 / 并发 / 边界） |
| 大改动边做边偏 | 代码写到哪算哪 | proposal → design → tasks，一次 change 一个意图 |

---

## 2. 目录约定

```
openspec/
├── config.yaml                  # OpenSpec 配置：schema、注入给 AI 的 context、各类产物的 rules、apply/archive 指引
├── project.md                   # 项目上下文入口（技术栈 / 模块 / 接口 / 文档地图 / 约定速记）
├── specs/                       # 【权威】系统当前行为（已实现并归档的）
│   ├── order/order-lifecycle/spec.md
│   ├── order/order-idempotency/spec.md
│   ├── order/order-timeout/spec.md
│   ├── inventory/stock-reservation/spec.md
│   ├── payment/payment-callback/spec.md
│   └── platform/messaging-reliability/spec.md
└── changes/                     # 进行中 / 已归档的变更
    ├── refactor-cola-layering/      # 进行中：{proposal,design,tasks}.md + .openspec.yaml
    ├── add-order-status-log/        # 进行中：多一个 specs/ 下的 delta
    └── archive/
        └── YYYY-MM-DD-<change-id>/  # 归档后的完整变更（含当时的 delta）
```

`AGENTS.md`（仓库根目录）是**任何 AI 工具的总入口**；`CLAUDE.md` 指向它。

### 2.1 一个 change 文件夹里有什么

| 文件 | 回答的问题 | 必需 |
| --- | --- | --- |
| `proposal.md` | 为什么做、改什么、影响哪些能力与模块 | 是 |
| `specs/<capability>/spec.md` | 相对当前 spec 的增量（`## ADDED / MODIFIED / REMOVED Requirements`） | 有行为变化时必需；纯重构/文档在 `.openspec.yaml` 写 `skip_specs: true` |
| `design.md` | 怎么做：上下文、目标/非目标、关键决策与取舍、风险 | 推荐（涉及设计决策时必需） |
| `tasks.md` | 实施清单（`- [ ]` 复选框，按任务组编号） | 是 |
| `.openspec.yaml` | 元数据：`schema: spec-driven`、`created: YYYY-MM-DD`、`skip_specs` 等 | 是 |

---

## 3. 文档体系分工（别写重了）

| 文档 | 角色 | 内容性质 |
| --- | --- | --- |
| `openspec/specs/**` | **行为契约**（WHAT） | 需求 + 场景，可被验收；不写类名/表名 |
| `openspec/changes/<id>/` | **进行中的变更** | 提案 / 设计 / 任务 / 规格增量 |
| `openspec/changes/archive/` | **历史记录** | 过去的 change 原文（为什么这么改） |
| `docs/DESIGN.md` | **学习蓝图 / 路线**（WHY + ROADMAP） | 16 个场景、方案对比、里程碑 M1–M7 |
| `docs/COLA-SPEC.md` | **实现规范**（HOW） | 分层、包结构、CQRS 命名、错误码、测试、PR 清单 |
| `docs/architecture.md` | 架构图、时序、ADR 摘要 | 图解与设计决策 |
| `docs/perf.md` | 索引设计、深分页、压测方法 | 性能专题 |
| `README.md` | 对外介绍 + 快速开始 | 面向访客 |

一句话：**specs 说「系统现在做什么」；DESIGN 说「打算学什么、为什么」；COLA-SPEC 说「代码怎么写」；archive 说「当时怎么想的」。**

---

## 4. Change 生命周期

```
          (可选) explore
               │
   ① propose ──┴─► openspec/changes/<id>/{proposal,design,tasks}.md + specs delta
                        │
   ② apply ─────────────┴─► 按 tasks.md 实现，逐项勾选 `- [x]`；每完成一组跑测试
                        │
   ③ verify ────────────┴─► 对照 specs 的场景逐条确认；测试全绿；无遗漏文档
                        │
   ④ archive ───────────┴─► 移到 changes/archive/YYYY-MM-DD-<id>/，
                            把 delta 合入 specs/（ADDED 追加 / MODIFIED 替换 / REMOVED 删除）
```

对应到 AI 工具里的技能（装好 OpenSpec 后）：`/openspec-propose`、`/openspec-apply-change`、`/openspec-archive-change`（不同工具前缀不同，如 Codex 用 `$openspec-propose`）。
**没有装 CLI 也能手工照做** —— 这套约定的本质就是目录 + Markdown 模板。

---

## 5. 写作规范

### 5.1 需求（Requirement）

- 一条需求**只讲一个可观察行为**，含且仅含一个 `SHALL` / `MUST`（RFC 2119）；
- 从外部能判断真假（「订单状态变为 CANCELLED」，不是「优雅处理取消」）；
- **不写实现**（不写类名、表名、框架、SQL）；实现写进 `design.md`；
- 命名用业务名词：`### Requirement: 超时未支付自动关单`

### 5.2 场景（Scenario）

- 每个需求**至少一个场景**；优先覆盖「最怕坏的那个情况」（失败 / 并发 / 边界 / 重复）；
- 格式：

```markdown
#### Scenario: 已支付订单不能取消
- GIVEN 一笔状态为 PAID 的订单
- WHEN 调用 POST /api/orders/{orderNo}/cancel
- THEN 返回「订单状态不允许该操作」业务错误
- AND 订单状态仍为 PAID
```

- 一个场景能直接翻译成一个测试用例（场景名 → 测试方法名）。

### 5.3 Delta 类型（只出现在 `changes/<id>/specs/...` 里）

| 章节 | 什么时候用 |
| --- | --- |
| `## ADDED Requirements` | 尚未存在的新行为 |
| `## MODIFIED Requirements` | 已有行为被改变 —— **写出完整的新版本**（不要用 ADDED 掩盖修改） |
| `## REMOVED Requirements` | 行为被删除（写明原因） |
| `## Purpose` | 仅当**新建** capability 时写一两句（已有 capability 不需要） |

- 纯重构 / 文档 / 工具类变更：不编造需求，在 `.openspec.yaml` 写 `skip_specs: true`；
- 一次 change 只做一件事（一个意图说得清）。出现「顺便还…」就拆成两个 change。

### 5.4 命名

- **change id**：kebab-case，动词开头 —— `add-` / `fix-` / `refactor-` / `remove-` / `update-`，例：`refactor-cola-layering`、`add-order-status-log`；
- **capability 路径**：`<领域>/<能力>`，例：`order/order-lifecycle`、`inventory/stock-reservation`、`payment/payment-callback`、`platform/messaging-reliability`；
- **归档目录**：`YYYY-MM-DD-<change-id>`。

### 5.5 一次 change 的推荐节奏

- 每个任务 ≤ 半天，可独立验证；
- tasks 里必须包含「跑测试」与「更新文档 / 归档」两类任务；
- 实现时若发现与 spec 不符：**先改 spec，再改代码**，别让两者漂移。

---

## 6. 团队协作流程

1. **先提 change，再写代码**：PR 里包含 `openspec/changes/<id>/` 的 proposal + spec delta（+ design / tasks）；
2. **评审看两样**：spec 的需求/场景是否覆盖了失败与并发分支；design 的取舍是否写清（为什么不用另一个方案）；
3. **apply 阶段**：PR 合并前把 `tasks.md` 勾完、跑全量测试；
4. **合并后归档**：`git mv openspec/changes/<id> openspec/changes/archive/YYYY-MM-DD-<id>`，并把 delta 合入 `openspec/specs/`（用 `openspec archive <id>` 会自动做这两步）；
5. **只改实现不改行为的重构**：`skip_specs: true`，在 proposal 里说清「行为不变 + 验证方式（测试全绿）」；
6. 代码评审清单（分层/命名/测试/错误码）见 `docs/COLA-SPEC.md §9`。

---

## 7. 新机器 / 新 Agent 上手 5 步

1. 读根目录 `AGENTS.md`；
2. 读 `openspec/project.md`（3 分钟了解项目与文档地图）；
3. 读 `openspec/specs/` 全部 spec（系统当前行为）；
4. `ls openspec/changes/` 看待办变更，读其 `proposal.md` / `tasks.md`；
5. 动手前读 `docs/COLA-SPEC.md`（实现规范）。

---

## 8. OpenSpec CLI（可选）

```bash
# 安装（Node ≥ 22.20）
npm install -g @fission-ai/openspec@latest
# 或在已有 openspec/ 目录的仓库里直接使用：
openspec list                 # 列出进行中的 change
openspec validate             # 校验 change / spec 结构
openspec archive <change-id>  # 归档：移动目录 + 合并 delta 到 specs/
```

- 不装 CLI 不影响协作（一切是纯 Markdown）；CLI 只负责「校验格式」和「自动归档搬运」；
- 命令名以 `openspec --help` 为准（v2.x 的写法可能有微调）；
- CI 建议：PR 上跑 `openspec validate --strict`，并检查「代码行为变更是否带了 spec delta」。

---

## 9. 本仓库当前的 OpenSpec 清单

### 已建立的 capability（`openspec/specs/`）

| capability | 覆盖 |
| --- | --- |
| `order/order-lifecycle` | 下单与预扣联动、状态机、详情、取消、用户分页 |
| `order/order-idempotency` | 幂等键去重、并发同键、失败不占键、超长校验、无键语义 |
| `order/order-timeout` | 超时关单、双通道触发（延迟消息 + 扫描）、超时幂等 |
| `inventory/stock-reservation` | 不超卖、同单同 SKU 一次、部分失败回补、确认/释放幂等、库存查询 |
| `payment/payment-callback` | 创建支付单、回调幂等、失败回调、支付驱动订单、并发保护、查询 |
| `platform/messaging-reliability` | Outbox 同事务、重试退避与死信、消费幂等、事件主题 |

### 进行中的 change

| change | 依赖 | 说明 |
| --- | --- | --- |
| （无进行中） | — | 下一个从 `docs/DESIGN.md` 里程碑里选 |

已归档：`archive/2026-12-30-refactor-cola-layering`（M0，纯重构 skip_specs：order-service 按 COLA 风格分包 + 字符串错误码 + ArchUnit）；`archive/2026-12-30-add-order-status-log`（M1，状态流水，delta 已合入 `specs/order/order-lifecycle`）；`archive/2026-12-30-refactor-cola-layering-inventory-payment`（M0 收尾，inventory / payment 同构分层，skip_specs）；`archive/2026-12-30-m2-consistency-hardening`（M2，并发/故障注入测试）；`archive/2026-12-30-m3-payment-refund`（M3，验签/金额校验/退款）；`archive/2026-12-30-m4-bucket-reconcile`（M4，分桶 + 对账）；`archive/2026-12-30-m5-pricing-coupon`（M5，价格与优惠，新增 `specs/order/pricing-coupon`）。
