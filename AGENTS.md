# AGENTS.md

本仓库是 **order-platform** —— 电商订单域微服务学习项目（Java 21 · Spring Boot 3.3 · Spring Cloud Alibaba · MySQL · Redis · RocketMQ）。
**任何 AI 工具（Claude Code / Codex / Cursor / Copilot / 其它）请先读本文件，再按下方顺序读文档。**

## 开始前必读（按顺序）

1. `openspec/project.md` —— 项目上下文：模块、接口、约定、在改什么
2. `openspec/config.yaml` —— OpenSpec 的 context / rules（写 spec 与任务时的规则）
3. `openspec/specs/**/spec.md` —— **系统当前行为（权威）**：每个能力的需求 + 场景
4. `openspec/changes/**` —— 进行中的变更（proposal / design / tasks / spec delta）
5. `docs/COLA-SPEC.md` —— 实现规范：分层 / CQRS 命名 / 错误码 / 测试 / PR 自检清单（**写代码前必读**）
6. `docs/DESIGN.md` —— 学习蓝图与路线图（16 个场景、方案对比、里程碑 M1–M7）
7. `docs/architecture.md`、`docs/perf.md` —— 架构时序与性能笔记

## 工作方式：SDD（规格驱动）

详细规范见 `docs/SDD.md`。核心规则：

- **行为变更必须先有 change**：在 `openspec/changes/<change-id>/` 写 `proposal.md` → `design.md` → `tasks.md` →（行为变化时）`specs/.../spec.md` 增量，然后才写代码。
- **纯重构 / 文档变更**：不写 spec 增量，在 `.openspec.yaml` 里 `skip_specs: true`，proposal 写明「行为不变 + 验证方式」。
- **一次 change 一个意图**；命名 `add-* / fix-* / refactor-* / remove-*`；capability 路径用 `<领域>/<能力>`（如 `order/order-lifecycle`）。
- **spec 只写可观察行为**（`SHALL` + `GIVEN/WHEN/THEN` 场景），不写类名/表名；实现细节写进 `design.md`。
- **改已有行为用 `## MODIFIED Requirements`**（写完整新版），新行为用 `## ADDED Requirements`，删除用 `## REMOVED Requirements`。
- 实现中若发现 spec 与代码打架：**先改 spec，再改代码**。
- 完成后：勾完 `tasks.md` → 跑测试 → 归档到 `openspec/changes/archive/YYYY-MM-DD-<id>/` 并把 delta 合入 `openspec/specs/`。

## 常用命令

```bash
mvn -q test                       # 全部单元测试（无需 Docker / 数据库）
mvn -q -pl order-service -am test # 只测某个模块
# OpenSpec CLI（可选，不装也能按约定手工维护）
openspec list | openspec validate | openspec archive <change-id>
```

本机（NAS）若 `mvn` 不在 PATH，用 `/opt/data/bin/mvn -s /opt/data/.m2/settings.xml -B test`。

## 代码约定（摘要，完整见 docs/COLA-SPEC.md）

- 分层：`adapter → app → domain ← infrastructure`；domain 不依赖 Spring / MyBatis / Feign。
- 用例 = `XxxCmdExe` / `XxxQryExe`（`app/executor/...`）；Controller ≤ 3 行；应用服务是薄壳。
- 金额 `long` 分；状态推进走聚合方法 + SQL 条件更新（CAS）；非法迁移抛 `BizException`。
- `@Transactional` 只在 app 层；跨服务调用经 domain 的 `*Gateway` 接口；事件走 Outbox + 消费幂等。
- 错误码为字符串语义码 `B_* / S_*`（`Result.code = "0"` 表示成功；错误码只增不改名）。
- 三个服务同一分层：`adapter → app → domain ← infrastructure`，各有 `ArchitectureTest` 守护。

## 当前在改什么

| change | 状态 |
| --- | --- |
| （无进行中） | 下一步从 `docs/DESIGN.md` 路线图选（M1 状态流水已归档） |
| `openspec/changes/archive/2026-12-30-refactor-cola-layering` | 已归档（M0）：order-service COLA 分层 + 字符串错误码 + ArchUnit |
| `openspec/changes/archive/2026-12-30-add-order-status-log` | 已归档（M1）：状态流水表 + 查询接口 |
| `openspec/changes/archive/2026-12-30-refactor-cola-layering-inventory-payment` | 已归档（M0 收尾）：inventory / payment COLA 分层 + ArchUnit |
| `openspec/changes/archive/2026-12-30-m2-consistency-hardening` | 已归档（M2）：H2 并发/故障注入测试 + Redis 异常降级 |
| `openspec/changes/archive/2026-12-30-m3-payment-refund` | 已归档（M3）：回调验签/金额校验 + 退款 + REFUNDED + restock |
| `openspec/changes/archive/2026-12-30-m4-bucket-reconcile` | 已归档（M4）：热点库存分桶 + 库存对账 |
| `openspec/changes/archive/2026-12-30-m5-pricing-coupon` | 已归档（M5）：价格计算 + 价格快照 + 优惠券核销 |
