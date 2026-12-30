# C10 价格计算与优惠

## 场景（业务里发生了什么）

结算页展示「原价 - 满减 - 优惠券 = 应付」，用户点提交后后端重新算一遍金额并落单；用户手里有满减券（满 X 减 Y），可能过期、不属于自己、已用过、未达门槛；同一张券可能被两个客户端同时提交。

## 问题（为什么会坏）

- 前端算的金额不可信（可篡改）；前端和后端两套规则会不一致 → 「结算页看到的 ≠ 提交后的」；
- 不保存价格快照：以后改满减规则/改商品价，历史订单金额与明细对不上（退款按分摊退、对账都会错）；
- 折扣分摊到行不严谨：四舍五入后各行之和 ≠ 总折扣，财务对不平；
- 优惠券并发核销：「先查 UNUSED 再更新」两个请求都查到 UNUSED → 一张券用两次；
- 应付金额可能被算成负数。

## 方案对比

| 问题 | 方案 | 结论 |
| --- | --- | --- |
| 金额计算 | ① 前端算 ② 后端各接口各写一份 ③ **纯函数 `PriceCalculator`，试算与下单共用** | ✅ ③：唯一事实来源，纯函数可表格驱动单测 |
| 折扣分摊 | ① 四舍五入（合计可能差 1 分）② 全部放最后一行 ③ **最大余数法** | ✅ ③：合计严格相等，分配均匀 |
| 券并发核销 | ① `SELECT` 后 `UPDATE`（有竞态）② 分布式锁 ③ **条件更新 CAS + 唯一约束兜底** | ✅ ③：`UPDATE ... WHERE status='UNUSED'` 影响 1 行才算核销 |
| 规则存储 | ① 写死在代码 ② 规则表（运营可配） | 本阶段 ② 的简化：档位常量在 domain（可审计、可单测），文档写明生产应迁到配置/规则引擎 |

## 实现

**规则（`PriceCalculator`，纯函数）**

- 原价总额 = Σ 行小计（单价 × 数量）
- 满减：档位 `100000→5000`、`200000→15000`、`500000→50000`（分），取满足门槛的**最高一档**（不叠加）
- 优惠券：门槛按**原价总额**判断；抵扣 ≤ 满减后的剩余应付
- 应付 = `max(0, 原价 - 满减 - 券)`；总优惠 = 原价 - 应付
- 分摊：最大余数法（按占比取整，剩余的分按余数从大到小逐分分配，余数相同靠前的行优先），保证 Σ 行分摊 = 总优惠 且 每行分摊 ≤ 该行小计

**价格快照**

- `Order` 新增 `originalAmount / discountAmount / userCouponId`，明细 `OrderItem.discountAmount`（每行分摊）
- `t_order`：`original_amount / discount_amount / user_coupon_id`；`t_order_item`：`discount_amount`
- `totalAmount` 语义不变 = 应付金额（= 支付金额），支付/退款链路无需改动

**优惠券**

- 表：`t_coupon`（模板）、`t_user_coupon`（用户券：`id, coupon_id, user_id, amount, threshold, status, used_order_no, used_at, expire_at`，`idx_user_status`、`idx_used_order`）
- 领域：`UserCoupon.isUsableBy(userId, originalAmount, now)`（UNUSED + 归属 + 未过期 + 达门槛）
- 核销（`CreateOrderCmdExe`）：校验 → `PriceCalculator` → `Order.createWithPricing` → 落单 → `UserCouponGateway.markUsed`（`UPDATE ... SET status='USED', used_order_no=? WHERE id=? AND user_id=? AND status='UNUSED'`）→ 失败抛 `B_COUPON_ALREADY_USED`（事务回滚，订单/库存都不落地，券也不变）
- 退券：`CancelOrderCmdExe` / `HandleOrderTimeoutCmdExe` 在取消 CAS 成功后 `releaseByOrderNo`（`USED → UNUSED`，幂等）；全额退款**不退券**（规则）
- 试算：`POST /api/orders/price-preview` → `PricePreviewQryExe` 共用 `PriceCalculator`；券不可用不报错，返回不带券金额 + `couponUsable=false`

## 验证

```bash
mvn -pl order-service -am test -Dtest=PriceCalculatorTest,UserCouponTest,CreateOrderCmdExeTest,CancelOrderCmdExeTest,HandleOrderTimeoutCmdExeTest,PricePreviewQryExeTest,UserCouponConcurrencyTest
```

**优惠组合用例表（`PriceCalculatorTest`）**

| 原价（分） | 券 | 满减 | 券抵扣 | 应付 | 用例 |
| --- | --- | --- | --- | --- | --- |
| 99999 | 无 | 0 | 0 | 99999 | 未达门槛 |
| 100000 | 无 | 5000 | 0 | 95000 | 满减边界（恰好达线） |
| 99999 | 无 | 0 | 0 | 99999 | 边界下方 |
| 600000 | 无 | 50000 | 0 | 550000 | 取最高档不叠加 |
| 250000 | 满200000减20000 | 15000 | 20000 | 215000 | 券 + 满减 |
| 600000 | 满200000减20000 | 50000 | 20000 | 530000 | 叠加 |
| 150000 | 满200000减20000 | 5000 | 0 | 145000 | 券未达门槛 |
| 100000 | 满0减200000 | 5000 | 95000 | 0 | 封底 0（券不超过剩余应付） |

- 分摊：两行 333/667 折扣 100 → 33/67；三行 1/1/1 折扣 2 → 1/1/0（余数相同靠前优先）；不变量测试（多组合 × 多折扣：Σ = 折扣、每行 ≤ 小计、非负）✅
- 下单：带券 → 快照 `original=1199800 / discount=70000 / total=1129800 / userCouponId=9001`，明细分摊 70000，券核销 ✅（`CreateOrderCmdExeTest.create_withCoupon`）
- 券不可用 / 不存在 / 核销 CAS 落空 → 对应错误码，不落单不预扣 ✅
- 取消 / 超时退券；已支付不可取消不退券；重复取消不退券 ✅（`CancelOrderCmdExeTest`、`HandleOrderTimeoutCmdExeTest`、`UserCouponConcurrencyTest.cancelOrder_releasesCoupon`）
- **同券并发**（H2 真实 SQL + 条件更新，20 线程不同幂等键）：恰 1 单成功、1 条券记录 `USED` 且 `used_order_no` = 成功订单号、其余 19 个被拒（`B_COUPON_ALREADY_USED` 或读到已用券 `B_COUPON_NOT_USABLE`）、订单/库存/outbox 都只有 1 份 ✅
- 试算：不带券 / 可用券 / 不可用券 / 不存在券 / 空明细 5 例 ✅

## 边界（不适用的场景、代价）

- 满减档位写死在 domain 常量：运营改规则需发版；生产应做成规则表 + 缓存并保留快照（历史订单不受影响，因为快照已落库）。
- 一个订单只能一张券（不叠加多券）；券门槛按原价而非「满减后金额」判断——这是业务规则选择，必须写进用户协议并保持前后端一致。
- 退券只覆盖「取消 / 超时」；全额退款不退券（财务口径），若业务要求退券需要在 `HandleOrderRefundedCmdExe` 增加 `releaseByOrderNo`（注意并发与重复事件已被消费幂等保护）。
- 并发同券时「读到已用」返回 `B_COUPON_NOT_USABLE`、「CAS 落空」返回 `B_COUPON_ALREADY_USED`：两个错误码对调用方语义都是「券不可用」，前端提示一致；如需统一可只保留一个。
- 分摊快照存的是分（整数），退款按行分摊退时直接用该快照，不要再重新计算。

## 思考题

1. 为什么优惠券门槛要用**原价**判断而不是「满减后的金额」？如果规则改成后者，快照里需要多存什么？
2. 试算与下单共用 `PriceCalculator`，但下单时还要校验券状态/归属——这两个步骤的先后顺序为什么重要？
3. 如果允许「多张券叠加」，`PriceCalculator` 与 `t_user_coupon` 的 CAS 需要怎么改？（提示：核销多张的原子性）
