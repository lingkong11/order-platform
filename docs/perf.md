# 数据库设计与性能优化

## 1. 索引设计

| 表 | 索引 | 支撑的查询 | 设计说明 |
| --- | --- | --- | --- |
| `t_order` | `uk_order_no (order_no)` | 按订单号查询 / 支付回调 / 超时消费 | 唯一点查，`type=const` |
| `t_order` | `idx_user_created (user_id, created_at DESC)` | 我的订单列表按时间倒序 | 最左前缀 `user_id` 等值 + `created_at` 有序，免 filesort；覆盖过滤 |
| `t_order` | `idx_status_expire (status, expire_at)` | 超时扫描 `WHERE status='PENDING_PAYMENT' AND expire_at < NOW() ORDER BY expire_at` | 等值 + 范围有序，范围扫描只扫过期行 |
| `t_stock` | `PK (sku_id)` | `UPDATE ... WHERE sku_id=? AND available_stock>=?` | 主键点查 + 条件更新，避免 select-then-update 竞态 |
| `t_stock_reservation` | `uk_order_sku (order_no, sku_id)` | 预扣幂等检查 / confirm / release 按订单查 | 覆盖 `WHERE order_no=?`（最左前缀） |
| `t_outbox` | `idx_status_next (status, next_retry_at)` | Relay 扫描 `WHERE status='PENDING' AND next_retry_at<=NOW()` | 过滤 + 范围，避免全表 |
| `t_payment` | `uk_pay_no (pay_no)` / `idx_order_no (order_no)` | 支付回调（按 payNo）/ 按订单查支付单 | 点查 / 等值 |
| `t_consumed_message` | `PK (message_id)` | 消费幂等检查 | 主键点查 |

**关键点**：

- 金额用 `BIGINT`（分）存储，不用 `DECIMAL`/浮点，避免精度与计算开销。
- 主键用 Snowflake ID（趋势递增），避免随机 UUID 主键导致 InnoDB 页分裂。
- 索引列区分度：`status` 只有 6 个值，单独建索引意义不大，所以与 `expire_at` 组成复合索引，让范围扫描只覆盖目标状态。

## 2. 深分页优化

订单列表接口当前使用 MyBatis-Plus `Page`（offset 分页），数据量大时应改为 **seek 分页**：

```sql
-- 传统 offset 分页：越往后越慢（要扫描并丢弃前 N 行）
SELECT * FROM t_order
WHERE user_id = ?
ORDER BY created_at DESC, id DESC
LIMIT 100000, 10;

-- seek（游标）分页：利用 idx_user_created，始终走索引定位
SELECT * FROM t_order
WHERE user_id = ?
  AND (created_at, id) < (?, ?)      -- 上一页最后一行的 (created_at, id)
ORDER BY created_at DESC, id DESC
LIMIT 10;
```

## 3. 慢 SQL 排查清单

对慢查询执行 `EXPLAIN` 时重点看：

| 字段 | 期望 | 说明 |
| --- | --- | --- |
| `type` | `const` / `eq_ref` / `ref` / `range` | 出现 `index` / `all` 需警惕 |
| `key` | 命中的索引名 | 不是预期索引 → 检查最左前缀 / 隐式类型转换 |
| `rows` | 估算扫描行数小 | 偏大说明索引选择性差或条件列缺失 |
| `Extra` | 尽量无 `Using filesort` / `Using temporary` | 排序/临时表是常见瓶颈 |

常见反模式（本项目已规避）：

- `SELECT *` 大字段拖慢查询 → 按需取列；
- `WHERE status = ? ORDER BY created_at` 却只有 `created_at` 索引 → 产生 filesort（本项目的 `idx_status_expire` 通过组合索引避免）；
- 在索引列上做函数运算（`DATE(created_at) = ...`）→ 索引失效，改为范围条件；
- 先查后改（`SELECT ... UPDATE`）→ 并发竞态，改为条件更新（`UPDATE ... WHERE available_stock >= ?`）。

## 4. 压测

脚本：`scripts/k6-order.js`（并发下单，默认 50 VU × 30s，可调 `VUS`/`DURATION`）。

```bash
# 1) 启动基础设施与 4 个服务
cd docker && docker compose up -d && cd ..
mvn -pl order-service -am spring-boot:run &
mvn -pl inventory-service spring-boot:run &
mvn -pl payment-service spring-boot:run &
mvn -pl gateway spring-boot:run &

# 2) 压测（需安装 k6）
k6 run -e BASE_URL=http://localhost:8080 scripts/k6-order.js
```

关注指标与基线：下单接口 P95 < 800ms、P99 < 1500ms、错误率 < 1%（阈值写在 k6 脚本中）。

> 说明：本仓库交付时**未在本地执行压测**（本地环境无 Docker 守护进程，无法启动 MySQL/Redis/RocketMQ），
> 上述为可复现的压测方法与阈值；在有 Docker 的机器上运行后，可将 `k6` 输出的 `http_req_duration` / `http_req_failed` 结果填入下表作为实测记录。
>
> | 场景 | VU | 吞吐 (req/s) | P50 (ms) | P95 (ms) | P99 (ms) | 错误率 |
> | --- | --- | --- | --- | --- | --- | --- |
> | 下单 | 50 | 待实测 | 待实测 | 待实测 | 待实测 | 待实测 |
