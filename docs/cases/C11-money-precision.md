# C11 金额与精度

## 场景（业务里发生了什么）

订单金额、折扣、退款、分摊、对账都要精确到「分」；任何一分钱的误差都会在财务/对账/退款分摊时被放大成对不平的账。

## 问题（为什么会坏）

- 用 `double`/`float`：`0.1 + 0.2 != 0.3`，金额越大精度越差；
- 百分比折扣/分摊四舍五入到分：各行分摊之和可能比总优惠多/少 1 分；
- 多币种/单位混用：元、分、万混在一起，接口约定不清；
- 展示层与存储层互转（元 ↔ 分）在边缘值（如 `19.99`）出现浮点误差。

## 方案与约定

| 约定 | 做法 |
| --- | --- |
| 存储 | 全链路用 `BIGINT` 存「分」（订单、支付、退款、优惠券、库存无关），数据库不存小数金额 |
| 领域 | `Money` 值对象（`long cents`）：`plus/minus/multiply/zero`，禁止 `double`/`float` 参与计算 |
| 分摊 | 最大余数法（见 C10）：整数除法取商 + 按余数分配，保证合计严格相等 |
| 折扣计算 | 券/满减都是整数减（分），不做百分比；若未来做折扣率，用整数基点（bps）计算并同样用最大余数法分配 |
| 退款 | 退款以分提交、按分累计；`t_payment.refunded_amount` + 条件更新保证 `Σ 退款 ≤ 实付` |
| 对账 | 对账时把双方金额转成字符串/整数比较，不做浮点转换 |

## 实现（代码位置）

- `order-service/domain/order/Money.java`：唯一金额值对象（`cents()`、`plus`、`minus`、`multiply`），`Order`/`OrderItem`/`PriceCalculator` 全部基于 `Money` 与 `long`
- `PriceCalculator.allocateDiscount`：纯整数运算（`discount * subtotal / original` + 余数排序）
- `t_payment.refunded_amount` / `t_order.refunded_amount`：`BIGINT` 条件更新
- 接口传输：JSON 数字为「分」（`totalAmount`、`amount`…），字段名/文档一致声明（单位：分）

## 验证

```bash
mvn -pl order-service -am test -Dtest=MoneyTest,PriceCalculatorTest
```

| 用例 | 结果 |
| --- | --- |
| `Money` 相加、单价×数量、负数拒绝、溢出抛 `ArithmeticException`（不静默截断） | ✅ `MoneyTest`（4 例） |
| 分摊不变量：多组金额 × 多组折扣，Σ 分摊 == 总折扣，每行 ≤ 小计，非负 | ✅ `PriceCalculatorTest.allocation_invariants` |
| 余数相同靠前行优先（确定性） | ✅ `allocation_equalRemainderTieBreaksByIndex` |
| 优惠封底 0、券不超过剩余应付 | ✅ `discountExceedingOriginal_clampedAtZero`、`couponCappedByRemainingPayable` |

## 边界（不适用的场景、代价）

- 不做多币种（所有金额隐含 CNY 分）；多币种需要 `currency` 字段与最小单位换算表。
- 不做汇率/税费计算（属于外部定价系统）。
- `totalAmount` 语义为「应付（= 原价 - 优惠）」，原价与优惠另存字段；读历史字段的下游需注意快照语义（见 C10）。

## 思考题

1. 为什么「最大余数法」能保证合计严格相等？如果改成「每行四舍五入」，误差最大是多少、怎么修正？
2. 如果未来有「9 折」这种折扣率，怎么用整数运算实现并避免分摊误差？
3. 为什么金额不在 DB 用 `DECIMAL` 而用 `BIGINT 分`？两者各自代价是什么？
