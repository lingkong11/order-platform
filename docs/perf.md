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

订单列表有两套分页：

| 接口 | 方式 | 适用 |
| --- | --- | --- |
| `GET /api/orders?userId=&page=&size=` | offset（MyBatis-Plus `Page`） | 兼容旧前端、浅页 |
| `GET /api/orders/cursor?userId=&cursor=&size=` | **游标（seek）** | 深翻页、导出、消息滚动加载 |

```sql
-- 传统 offset 分页：越往后越慢（要扫描并丢弃前 N 行）
SELECT * FROM t_order
WHERE user_id = ?
ORDER BY created_at DESC, id DESC
LIMIT 100000, 10;

-- seek（游标）分页：走 (user_id, created_at DESC, id DESC) 索引定位，只取一页
SELECT * FROM t_order
WHERE user_id = ?
  AND (created_at < ? OR (created_at = ? AND id < ?))   -- 上一页最后一行的 (created_at, id)
ORDER BY created_at DESC, id DESC
LIMIT 10;
```

- 索引：`idx_user_created (user_id, created_at DESC, id DESC)`（M7 之前的索引缺 `id`，`id` 是排序 tiebreaker 也是 seek 条件，必须进索引）。
- 游标：`base64url("{createdAtEpochMilli}:{id}")`，不透明；查询返回 `size + 1` 条判断 `hasMore`。
- 为什么排序键要 `(created_at, id)`：同一毫秒可能有多笔订单，只用 `created_at` 翻页会重复/漏行；Snowflake `id` 唯一且递增，做 tiebreaker。

**实测（本机，H2 内存库 3000 行、每页 20、翻完 150 页）**：

```
run 1: [DEEP-PAGE] offset: total=945ms deepPage=3ms  | cursor: total=1816ms deepPage=16ms
run 2: [DEEP-PAGE] offset: total=891ms deepPage=2ms  | cursor: total=1716ms deepPage=3ms
```

如实说明：**H2 上 offset 反而更快**（内存库对 `OFFSET 2980` 几乎没有代价，而游标每页多一次 MyBatis 调用 + 游标编解码）。这组数字只证明了**两种分页结果完全一致（不重不漏）**，不代表游标在 MySQL 上更快。

**在 MySQL 上验证 seek 收益的方法**（本机无 Docker/MySQL，未实测）：

```sql
-- 1) offset 深页：type=range 但 rows≈offset+limit（要扫 100010 行再丢 100000 行）
EXPLAIN ANALYZE SELECT * FROM t_order WHERE user_id = 1
ORDER BY created_at DESC, id DESC LIMIT 100000, 10;

-- 2) seek：rows≈10（索引定位后只读一页）
EXPLAIN ANALYZE SELECT * FROM t_order WHERE user_id = 1
  AND (created_at < '2026-01-01 00:00:00' OR (created_at = '2026-01-01 00:00:00' AND id < 123))
ORDER BY created_at DESC, id DESC LIMIT 10;

-- 3) 造数据的脚本（100 万行）：
--    INSERT INTO t_order ... SELECT ... FROM information_schema.columns ... LIMIT 1000000;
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

### 4.1 进程内基准（本项目实测，可一条命令复现）

本机交付时没有 Docker（无法启动 MySQL/Redis/RocketMQ）也没有 `k6`，所以除了下面「有 Docker 时再做」的 k6 阶梯压测外，另外给了一个**不依赖外部中间件**的进程内基准：`OrderPathBenchmarkTest`。

- 路径：真实 `CreateOrderCmdExe` → 真实 MyBatis Mapper + H2（`MODE=MySQL`）+ 真实事务 → 写 `t_order` / `t_order_item` / `t_order_status_log` / `t_outbox` / `t_idempotent`
- 替身：库存为内存假实现（`FakeInventoryGateway`），MQ 为 mock（不真正发消息）；**不含** Redis Lua 与网络开销
- 命令：`mvn -pl order-service -am test -Dtest=OrderPathBenchmarkTest -Dsurefire.failIfNoSpecifiedTests=false`
- 输出：测试日志里的 `[BENCH] ...` 行

两次运行（同一台 aarch64 容器，JDK 21，4 核可用）的结果：

| 运行 | 并发 | 样本数 | 耗时 | 吞吐 (ops/s) | P50 | P95 | P99 | max |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| run 1 | 单线程 | 1000 | 2803 ms | **357** | 2.26 ms | 3.47 ms | 18.49 ms | 55.62 ms |
| run 1 | 8 线程 | 1600 | 3757 ms | **426** | — | — | — | — |
| run 2 | 单线程 | 1000 | 3084 ms | **324** | 2.35 ms | 3.65 ms | 27.59 ms | 58.07 ms |
| run 2 | 8 线程 | 1600 | 3438 ms | **465** | — | — | — | — |

**怎么读这组数字**：

- 单线程 300+ ops/s、P99 在 20–30 ms 量级，说明这条路径本身（5 张表写入 + 2 次幂等查询）在 H2 上是「一次下单 ≈ 3 ms」的量级；
- 8 线程只有 430–465 ops/s，远没到 8 倍——瓶颈在 H2 的单库锁与同一张 `t_outbox`/`t_order` 的写入竞争，不是业务代码；真实 MySQL 上要重新测，**不能把这两个数字当成生产容量**；
- 该基准的用途是「改代码前后对比」：例如把幂等查询加索引、把状态流水批量写入，改完再跑一次，看 QPS/分位有没有变化。

### 4.2 k6 阶梯压测（需 Docker + k6，交付时未执行）

脚本：`scripts/k6-order.js`，`ramping-vus` 阶梯：0 → 10 VU（30s）→ 30 VU（30s）→ 60 VU（1m）→ 100 VU（1m）→ 0（30s），带 `Idempotency-Key` 与 `X-Trace-Id`。

阈值（脚本内 `thresholds`）：

| 指标 | 阈值 | 含义 |
| --- | --- | --- |
| `http_req_duration` | p(95) < 800 ms、p(99) < 1500 ms | 阈值内请求的延迟上限 |
| `http_req_failed` | rate < 1% | 非 200/429 的失败率（429 通过 `expectedStatuses` 视为预期状态） |
| `checks` | rate > 99% | 响应状态必须是 200 或 429 |
| `order_created` | count > 0 | 至少有订单被创建（防止脚本打错接口全 429） |

自定义指标：`order_created`（200）、`order_throttled`（429）、`order_failed`（其他状态）。

```bash
# 1) 启动基础设施与 4 个服务
cd docker && docker compose up -d && cd ..
mvn -pl order-service -am spring-boot:run &
mvn -pl inventory-service spring-boot:run &
mvn -pl payment-service spring-boot:run &
mvn -pl gateway spring-boot:run &

# 2) 冒烟（10s，2 VU）
k6 run -e BASE_URL=http://localhost:8080 -e SMOKE=1 scripts/k6-order.js

# 3) 阶梯压测
k6 run -e BASE_URL=http://localhost:8080 scripts/k6-order.js

# 4) 观察限流是否生效（期望：VU 拉到 100 时 order_throttled > 0，且 /actuator/prometheus 里
#    order_create_total{result="rate_limited"} 增长）
curl -s http://localhost:8081/actuator/prometheus | grep -E 'order_create_total|biz_errors_total|outbox_messages'
```

> **如实说明**：交付时本机没有 `k6` 二进制（`which k6` 无结果）、没有 Docker 守护进程，以上 k6 阶梯压测**未实际执行**，下面的结果表需要你在有 Docker 的机器上跑完后填入；4.1 的进程内基准是在本机真实跑出来的数字。
>
> | 阶梯 | VU | 吞吐 (req/s) | P50 (ms) | P95 (ms) | P99 (ms) | 错误率 | 429 比例 |
> | --- | --- | --- | --- | --- | --- | --- | --- |
> | 1 | 10 | 待实测 | 待实测 | 待实测 | 待实测 | 待实测 | 待实测 |
> | 2 | 30 | 待实测 | 待实测 | 待实测 | 待实测 | 待实测 | 待实测 |
> | 3 | 60 | 待实测 | 待实测 | 待实测 | 待实测 | 待实测 | 待实测 |
> | 4 | 100 | 待实测 | 待实测 | 待实测 | 待实测 | 待实测 | 待实测 |