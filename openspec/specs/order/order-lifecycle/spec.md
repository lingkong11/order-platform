# 订单生命周期 Specification

## Purpose

订单从创建到完成或取消的完整生命周期行为：创建与库存预扣的联动、状态机合法迁移、订单查询与用户取消。

## Requirements

### Requirement: 创建订单并预扣库存

系统 SHALL 在收到创建订单请求时创建订单，并在全部商品库存预扣成功后把订单推进到待支付（`PENDING_PAYMENT`），返回订单号、状态与支付截止时间。

#### Scenario: 下单成功

- GIVEN 用户提交的订单包含 2 个库存充足的 SKU
- WHEN 调用 `POST /api/orders`
- THEN 返回订单号、状态 `PENDING_PAYMENT`、支付截止时间
- AND 订单明细包含 2 条记录，总金额等于各明细「单价 × 数量」之和

#### Scenario: 请求缺少用户或商品明细

- GIVEN 创建请求缺少 userId 或 items 为空
- WHEN 调用 `POST /api/orders`
- THEN 返回参数错误（400），且不创建订单

#### Scenario: 商品明细非法

- GIVEN 某个明细的 quantity ≤ 0 或 price < 0
- WHEN 调用 `POST /api/orders`
- THEN 返回参数错误（400），且不创建订单

### Requirement: 库存不足时拒绝下单并回补

系统 SHALL 在任一商品库存不足时拒绝创建订单，返回库存不足业务错误，并且不留下部分预扣的库存占用。

#### Scenario: 第二个商品库存不足

- GIVEN 订单包含商品 A（库存充足）与商品 B（库存不足）
- WHEN 调用 `POST /api/orders`
- THEN 返回库存不足错误
- AND 订单不被保留（不会出现可支付的半成品订单）
- AND 商品 A 本次已预扣的库存被回补（可用库存恢复到下单前）

### Requirement: 订单状态机

系统 SHALL 只允许以下状态迁移：`CREATED → PENDING_PAYMENT`、`CREATED → CANCELLED`、`PENDING_PAYMENT → PAID`、`PENDING_PAYMENT → CANCELLED`、`PAID → SHIPPED`、`SHIPPED → COMPLETED`；终态 `COMPLETED` 与 `CANCELLED` 不允许迁移到任何状态。

#### Scenario: 已支付订单不能取消

- GIVEN 一笔状态为 `PAID` 的订单
- WHEN 调用 `POST /api/orders/{orderNo}/cancel`
- THEN 返回「订单状态不允许该操作」业务错误
- AND 订单状态仍为 `PAID`

#### Scenario: 不能跳过支付

- GIVEN 一笔状态为 `CREATED` 的订单
- WHEN 尝试把它迁移到 `PAID`
- THEN 迁移被拒绝（`CREATED` 只允许到 `PENDING_PAYMENT` 或 `CANCELLED`）

### Requirement: 查询订单详情

系统 SHALL 支持按订单号查询订单，返回订单状态、金额、支付截止时间与商品明细。

#### Scenario: 订单存在

- GIVEN 已存在订单号 O
- WHEN 调用 `GET /api/orders/{orderNo}`
- THEN 返回该订单的订单号、用户、总金额、状态、截止时间与全部明细

#### Scenario: 订单不存在

- GIVEN 订单号不存在
- WHEN 调用 `GET /api/orders/{orderNo}`
- THEN 返回「订单不存在」业务错误

### Requirement: 用户取消订单

系统 SHALL 允许状态为 `CREATED` 或 `PENDING_PAYMENT` 的订单被用户取消；取消后订单状态变为 `CANCELLED`，并释放该订单预扣的库存（只释放一次）。

#### Scenario: 待支付订单取消

- GIVEN 一笔 `PENDING_PAYMENT` 状态的订单
- WHEN 调用 `POST /api/orders/{orderNo}/cancel`
- THEN 返回订单状态 `CANCELLED`
- AND 该订单预扣的库存被释放（可用库存增加）

#### Scenario: 重复取消

- GIVEN 一笔已 `CANCELLED` 的订单
- WHEN 再次调用取消接口
- THEN 返回「订单状态不允许该操作」业务错误
- AND 库存不会被重复回补

### Requirement: 按用户分页查询订单

系统 SHALL 支持按用户分页查询订单，按创建时间倒序返回，单页最多 100 条。

#### Scenario: 正常分页

- GIVEN 用户有 15 笔订单
- WHEN 调用 `GET /api/orders?userId={U}&page=1&size=10`
- THEN 返回创建时间最新的 10 笔订单

#### Scenario: 缺少用户参数

- GIVEN 请求未提供 userId
- WHEN 调用 `GET /api/orders`
- THEN 返回参数错误（400）

### Requirement: 状态变更流水

系统 SHALL 在订单每次状态迁移成功时记录一条状态流水，包含订单号、变更前状态、变更后状态、迁移原因与发生时间；流水与状态变更在同一事务中写入，迁移失败时不产生流水。

#### Scenario: 支付成功记录流水

- GIVEN 订单处于 `PENDING_PAYMENT`
- WHEN 支付成功事件处理完成
- THEN 新增一条流水：from=`PENDING_PAYMENT`、to=`PAID`、原因=`PAYMENT`

#### Scenario: 超时关单记录流水

- GIVEN 订单处于 `PENDING_PAYMENT` 且已过支付截止时间
- WHEN 超时处理完成
- THEN 新增一条流水：from=`PENDING_PAYMENT`、to=`CANCELLED`、原因=`TIMEOUT`

#### Scenario: 用户取消记录流水

- GIVEN 订单处于 `PENDING_PAYMENT`
- WHEN 用户取消成功
- THEN 新增一条流水：from=`PENDING_PAYMENT`、to=`CANCELLED`、原因=`USER_CANCEL`

#### Scenario: 迁移失败不写流水

- GIVEN 订单已处于 `PAID`
- WHEN 用户取消请求被拒绝
- THEN 不产生新的状态流水

### Requirement: 查询订单状态流水

系统 SHALL 提供按订单号查询状态流水的接口，按发生时间正序返回该订单的全部流水。

#### Scenario: 查询流水

- GIVEN 订单 O 依次经历了创建、支付成功
- WHEN 调用 `GET /api/orders/{orderNo}/status-logs`
- THEN 按时间正序返回对应的流水记录

#### Scenario: 查询不存在的订单的流水

- GIVEN 订单号不存在
- WHEN 调用 `GET /api/orders/{orderNo}/status-logs`
- THEN 返回「订单不存在」业务错误

### Requirement: 已支付订单退款

系统 SHALL 在收到退款成功事件后累计订单已退金额；当累计退款达到应付金额时，订单状态 SHALL 由 `PAID` 迁移为 `REFUNDED` 并回补库存；部分退款时订单保持 `PAID`。

#### Scenario: 全额退款

- GIVEN 订单 O 状态为 PAID，应付 1000 分，已退 0
- WHEN 收到退款事件 amount=1000
- THEN 订单状态为 REFUNDED，`refunded_amount=1000`
- AND 写入一条状态流水（reason=REFUND）
- AND 调用库存 `restock`

#### Scenario: 部分退款

- GIVEN 订单 O 状态为 PAID，应付 1000 分
- WHEN 收到退款事件 amount=300
- THEN 订单保持 PAID，`refunded_amount=300`
- AND 不调用库存 `restock`

#### Scenario: 退款事件重复投递

- GIVEN 同一退款事件已处理
- WHEN 再次投递
- THEN `refunded_amount` 不重复累加，状态不变

#### Scenario: 对已取消订单退款事件

- GIVEN 订单状态为 CANCELLED
- WHEN 收到退款事件
- THEN 不改变订单状态，记录错误日志并确认消费

### Requirement: 下单接口限流

系统 SHALL 对下单接口做 QPS 限流（阈值可配置，默认 100 QPS）；超过阈值 SHALL 快速失败并返回限流业务错误（HTTP 429），且不创建订单、不占用幂等键与库存。

#### Scenario: 超过阈值被限流

- GIVEN 限流阈值 QPS=1
- WHEN 同一秒内连续调用下单接口
- THEN 第二次起返回限流错误（429）
- AND 未创建订单（`t_order` 无新增、库存未被预扣）

#### Scenario: 阈值内正常下单

- GIVEN 限流阈值 QPS=100
- WHEN 单次调用下单接口
- THEN 正常创建订单

#### Scenario: 限流先于业务处理

- GIVEN 请求携带 `Idempotency-Key`
- WHEN 请求被限流
- THEN 不写入幂等键记录（该 key 之后仍可正常下单）

### Requirement: 用户订单游标分页

系统 SHALL 提供按用户查询订单的游标分页：按 `created_at` 倒序、同一时间按 `id` 倒序返回；响应 SHALL 包含本页订单、下一页游标与是否还有更多；游标 SHALL 不透明（客户端只回传不解析）；`size` 超过 100 SHALL 被截断为 100；非法游标 SHALL 返回参数错误（400）。

#### Scenario: 翻完所有页不重复不遗漏

- GIVEN 某用户有 25 笔订单
- WHEN 用 `size=10` 依次调用游标分页直到 `hasMore=false`
- THEN 共返回 3 页（10 / 10 / 5）
- AND 25 笔订单全部出现且各出现一次，顺序与 `(created_at DESC, id DESC)` 一致

#### Scenario: 首页（无游标）

- GIVEN 请求不带 `cursor`
- WHEN 调用游标分页
- THEN 返回最新的一页订单
- AND `nextCursor` 非空（还有更多时）

#### Scenario: 非法游标

- GIVEN `cursor` 为任意不可解析的字符串
- WHEN 调用游标分页
- THEN 返回参数错误（400）

#### Scenario: 超过最大页大小

- GIVEN `size=1000`
- WHEN 调用游标分页
- THEN 本页最多返回 100 条

#### Scenario: 没有更多数据

- GIVEN 已经是最后一页
- WHEN 调用游标分页
- THEN `hasMore=false` 且 `nextCursor` 为空
