# Design

## Context

- 依赖 `refactor-cola-layering` 完成后的结构（Executor + Gateway）；未完成前不动手
- 现有状态写入点共 4 处：创建（CREATED → PENDING_PAYMENT）、取消（→ CANCELLED）、超时（→ CANCELLED）、支付成功（→ PAID）

## Goals / Non-Goals

**Goals:**

- 每次成功迁移写一条不可变流水，与状态变更同事务
- 提供按订单号正序查询的接口
- 表规模可增长（订单状态流水可能有千万级），索引按查询模式设计

**Non-Goals:**

- 不做流水的倒查/报表/归档（后续 S16 数据规模时再考虑）
- 不记录库存/支付服务的内部状态变化（各自管各自的流水，需要时再建）

## Decisions

### D1：表结构

```sql
CREATE TABLE t_order_status_log (
    id          BIGINT      NOT NULL,
    order_no    VARCHAR(32) NOT NULL,
    from_status VARCHAR(24) NULL,          -- 首次创建时为 NULL
    to_status   VARCHAR(24) NOT NULL,
    reason      VARCHAR(32) NOT NULL,      -- CREATE / PAYMENT / USER_CANCEL / TIMEOUT
    created_at  DATETIME    NOT NULL,
    PRIMARY KEY (id),
    KEY idx_order_no_time (order_no, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
```

- 主键 Snowflake（与其它表一致）；`order_no + created_at` 联合索引直接服务「按单号查询 + 正序」。
- 不建外键：订单与流水同库、由应用保证事务内一致；便于后续按 `order_no` 归档/分表。

### D2：写入位置

- 在 `OrderGatewayImpl` 的条件更新（CAS）成功后，同一事务内插入一条流水（由 `OrderGatewayImpl` 内部完成：`updateStatusCas` 返回 true → `insert log`）。
- **为什么放在 Gateway 而不是 Executor**：CAS 是否成功只有 Gateway 知道；放在同一方法里保证「状态变了必有流水、流水不单独存在」。
- 原因（reason）作为参数传入 `OrderGateway.updateStatus(orderNo, from, to, reason)`；枚举 `StatusChangeReason` 放 `domain/order`。

### D3：接口

- `GET /api/orders/{orderNo}/status-logs` → `Result<List<OrderStatusLogDTO>>`
- 走 `GetOrderStatusLogQryExe`：先校验订单存在（不存在抛 `B_ORDER_NOT_FOUND`），再按 `(order_no, created_at)` 正序查询。

## Risks / Trade-offs

- 每次状态变更多一次 `INSERT`：可以接受（单行插入，写入点低峰）；后续量大再考虑异步/合并
- 流水不记录操作人（目前系统无用户体系）：先记录 `reason`，后续有用户上下文再加 `operator`
