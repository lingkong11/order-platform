# Tasks

## 1. 领域

- [x] 1.1 `PriceCalculator`（满减档位 + 券 + 最低 0 + 最大余数分摊）+ `Pricing` 结果
- [x] 1.2 `UserCoupon`（`isUsableBy`）+ `CouponStatus` + `UserCouponGateway`（find / markUsed CAS / releaseByOrderNo）
- [x] 1.3 `Order`：`originalAmount / discountAmount / userCouponId`、`createWithPricing`；`OrderItem.discountAmount`
- [x] 1.4 错误码 `B_COUPON_NOT_FOUND` / `B_COUPON_NOT_USABLE` / `B_COUPON_ALREADY_USED`

## 2. 应用与基础设施

- [x] 2.1 `CreateOrderCmd.userCouponId`；`CreateOrderCmdExe` 计算价格 + 核销 CAS；`CancelOrderCmdExe`/`HandleOrderTimeoutCmdExe` 退券
- [x] 2.2 `PricePreviewQryExe` + `POST /api/orders/price-preview`
- [x] 2.3 `t_user_coupon` DDL + `UserCouponDO/Mapper/GatewayImpl`；`t_order`/`t_order_item` 新列与 Converter；DTO/Assembler 增字段
- [x] 2.4 `init.sql` 种子券 + H2 schema

## 3. 测试

- [x] 3.1 `PriceCalculatorTest`（优惠组合用例表 + 分摊）
- [x] 3.2 `CreateOrderCmdExeTest` / `CancelOrderCmdExeTest` / `HandleOrderTimeoutCmdExeTest` 新用例
- [x] 3.3 `UserCouponConcurrencyTest`（H2：同券并发只成功一单）
- [x] 3.4 `PricePreviewQryExeTest`

## 4. 收尾

- [x] 4.1 `docs/cases/C10-pricing-coupon.md` + `C11-money-precision.md`
- [x] 4.2 DESIGN/README/architecture 更新；delta 合并、归档、全套测试绿


---

**完成记录（2026-12-30）**：`PriceCalculator`（满减最高档 + 券门槛按原价 + 封底 0 + 最大余数分摊）；订单/明细价格快照（`original_amount/discount_amount/user_coupon_id` + 行 `discount_amount`）；`t_user_coupon` CAS 核销 + 取消/超时退券；试算接口。同券并发 20 线程恰 1 单成功（H2）。全套 209 测试绿（common 9 · order 95 · inventory 60 · payment 45）。文档 `docs/cases/C10`、`C11`。
