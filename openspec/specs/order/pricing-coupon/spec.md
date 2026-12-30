# 价格与优惠 Specification

## Purpose

下单/试算统一的价格计算（满减 + 优惠券 + 最大余数分摊）、价格快照、优惠券核销与退券。

## Requirements

### Requirement: 价格计算与行分摊

系统 SHALL 提供纯函数 `PriceCalculator` 计算订单金额：原价总额 = 各行小计之和；满减按原价总额取满足门槛的最高一档；优惠券按原价总额判断门槛，抵扣金额不超过剩余应付；应付金额最低为 0；折扣按最大余数法分摊到行且各行分摊之和严格等于总折扣。

#### Scenario: 未达满减门槛

- GIVEN 商品原价总额 99999 分，无券
- WHEN 计算价格
- THEN 满减 0、应付 99999

#### Scenario: 达到满减门槛

- GIVEN 商品原价总额 100000 分，无券
- WHEN 计算价格
- THEN 满减 5000、应付 95000

#### Scenario: 多档满减取最高档且不叠加

- GIVEN 商品原价总额 600000 分，无券（档位 100000→5000、200000→15000、500000→50000）
- WHEN 计算价格
- THEN 满减 50000（只取最高一档，不累加），应付 550000

#### Scenario: 满减 + 优惠券叠加

- GIVEN 原价 600000 分，券（满 200000 减 20000）
- WHEN 计算价格
- THEN 满减 50000、券 20000、总优惠 70000、应付 530000

#### Scenario: 优惠超过原价

- GIVEN 原价 100000 分，券（满 0 减 200000）
- WHEN 计算价格
- THEN 应付 0（不为负）

#### Scenario: 折扣分摊到行（最大余数法）

- GIVEN 两行小计 333 与 667，总折扣 100
- WHEN 分摊
- THEN 分摊为 33 与 67（最大余数分配，合计 = 100）

### Requirement: 价格快照与下单

系统 SHALL 在下单时把原价、总优惠、应付金额、用户券与各行分摊折扣写入订单（快照），后续改规则/改价不影响历史订单；`totalAmount` SHALL 等于应付金额。

#### Scenario: 带券下单

- GIVEN 用户 1001 持有一张未使用、未过期、满足门槛的券
- WHEN 带 `userCouponId` 创建订单
- THEN 订单 `originalAmount / discountAmount / totalAmount` 与 `PriceCalculator` 结果一致
- AND 订单 `userCouponId` 为该券
- AND 券状态变为 USED，`usedOrderNo` 为该订单号

### Requirement: 优惠券核销（并发只成功一次）

系统 SHALL 通过条件更新 `UPDATE t_user_coupon SET status='USED', used_order_no=? WHERE id=? AND user_id=? AND status='UNUSED'` 核销优惠券；同一张券并发下单 SHALL 只有一个订单成功，其余返回 `B_COUPON_ALREADY_USED`。

#### Scenario: 同一张券并发下单

- GIVEN 一张 UNUSED 的用户券
- WHEN N 个并发下单请求都使用该券（不同 Idempotency-Key）
- THEN 只有 1 个订单创建成功
- AND 券只被核销一次，`used_order_no` 为成功订单号
- AND 其余请求返回 `B_COUPON_ALREADY_USED` 且未创建订单

#### Scenario: 券不可用

- GIVEN 券不存在 / 已使用 / 已过期 / 不属于当前用户 / 未达门槛
- WHEN 下单使用该券
- THEN 返回 `B_COUPON_NOT_FOUND` 或 `B_COUPON_NOT_USABLE`，不创建订单

### Requirement: 取消退券

系统 SHALL 在订单被用户取消或超时关单后把该订单使用的券恢复为 UNUSED（清除 `used_order_no`）；重复取消 SHALL 不重复退券。

#### Scenario: 取消订单退券

- GIVEN 订单使用了券 C，状态 PENDING_PAYMENT
- WHEN 用户取消或超时关单成功
- THEN 券 C 状态变为 UNUSED，`used_order_no` 为空

#### Scenario: 重复退券

- GIVEN 订单已取消且券已退回
- WHEN 再次触发取消/超时
- THEN 券保持 UNUSED，`used_order_no` 不被其他订单占用

### Requirement: 价格试算

系统 SHALL 提供 `POST /api/orders/price-preview`，与下单共用同一 `PriceCalculator`；券不可用时返回不带券的金额并标记 `couponUsable=false`（不创建订单、不核销券）。

#### Scenario: 试算不带券

- GIVEN 原价 600000 分
- WHEN 调用试算
- THEN 返回满减 50000、应付 550000、`couponUsable=true`

#### Scenario: 试算带不可用券

- GIVEN 原价 1000 分，券门槛 100000
- WHEN 调用试算并带该券
- THEN 券折扣 0、应付 = 满减后金额、`couponUsable=false`
