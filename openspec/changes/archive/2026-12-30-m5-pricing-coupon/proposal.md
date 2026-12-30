# Proposal

## Why

订单金额目前就是「明细小计之和」，没有优惠能力：不能做满减、不能用券、不能试算；没有价格快照，后续改价/改规则会让历史订单金额与明细分摊对不上（退款分摊、对账都会错）。

## What Changes

- **PriceCalculator 纯函数**（domain）：`满减`（取满足门槛的最高一档，不叠加同档）+ `优惠券`（满 X 减 Y）→ `originalAmount / fullReduction / couponDiscount / discountAmount / payableAmount`（最低 0）；折扣按**最大余数法**分摊到行（合计严格相等）
- **价格快照**：`Order` 记录 `originalAmount / discountAmount / payableAmount(=totalAmount) / userCouponId`，明细记录每行 `discountAmount`；`t_order` 加 `original_amount / discount_amount / user_coupon_id`，`t_order_item` 加 `discount_amount`
- **优惠券**：`t_coupon` + `t_user_coupon`（`UNUSED → USED` CAS 核销，`used_order_no` 关联订单）；下单时同券并发只成功一单；取消/超时退券（`USED → UNUSED`）；全额退款不退券（规则明确写入文档）
- **试算接口**：`POST /api/orders/price-preview` 与下单共用 `PriceCalculator`，返回原价/满减/券/应付与券是否可用
- 错误码：`B_COUPON_NOT_FOUND`、`B_COUPON_NOT_USABLE`、`B_COUPON_ALREADY_USED`

## Capabilities

### New Capabilities

- `order/pricing-coupon`：价格计算（满减 + 优惠券 + 分摊）、价格快照、优惠券核销/退券

### Modified Capabilities

（无）

## Impact

- 表：`t_order` +3 列、`t_order_item` +1 列、新增 `t_coupon` / `t_user_coupon`
- API：下单请求可带 `userCouponId`；新增试算接口；订单 DTO 增加 `originalAmount / discountAmount / userCouponId`
- 兼容：`totalAmount` 语义不变（= 应付金额，即支付金额）
