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
