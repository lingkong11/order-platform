# C5 支付回调

## 场景（业务里发生了什么）

第三方支付渠道会异步回调「支付成功/失败」。回调可能**重复**、**乱序**（先后到达不同结果）、**伪造**（有人知道 `payNo` 就自己发请求）、**金额被篡改**；同时回调可能与「超时关单」在毫秒级并发。

## 问题（为什么会坏）

- 不验签：任何人可把任意支付单标为已支付（白嫖）；
- 不校验时间戳：截获的合法回调可被无限重放；
- 不校验金额：用 1 分钱的支付单回调去骗 1000 元的订单；
- 重复回调：重复发 `ORDER_PAID` → 重复确认库存 / 重复下游副作用；
- 回调与超时并发：已取消订单又被置为已支付（或反过来）。

## 方案对比

| 问题 | 方案 | 结论 |
| --- | --- | --- |
| 伪造回调 | ① 只信内网来源 IP ② 共享密钥 HMAC 签名 ③ 渠道证书验签（RSA） | 演示用 ② HMAC-SHA256（对称、易实现）；生产接渠道 SDK 用 ③ |
| 重放 | ① `t_payment` 状态 CAS 天然幂等 ② 时间戳窗口 ③ nonce 缓存 | ②③ 组合；窗口 300s 足够覆盖渠道重试，nonce 缓存留作扩展 |
| 金额篡改 | payment 校验回调金额 = 支付单金额；order 消费时校验 = 订单应付 | ✅ 双层校验 |
| 重复回调 | 状态 CAS（`INIT → SUCCESS`）+ 幂等返回当前状态 | ✅ |
| 回调 vs 超时 | 两边都是 `WHERE status=PENDING_PAYMENT` 的 CAS | ✅ 只有一个生效 |
| 乱序（先成功后失败） | 非 `INIT` 直接幂等返回，不覆盖终态 | ✅ |

## 实现

- **签名**：`sign = hex(HMAC-SHA256(secret, payNo|amount|success|timestamp))`；`HmacCallbackSigner`（infrastructure）实现 `CallbackSignerGateway`（domain），`MessageDigest.isEqual` 常量时间比较。
- **验签顺序**（`PaymentCallbackCmdExe`）：参数完整 → 时间窗（`payment.callback.window-seconds=300`）→ 验签 → 支付单存在 → 金额一致 → 非 INIT 幂等返回 → CAS → outbox `ORDER_PAID`。
- **错误码**：`B_SIGNATURE_INVALID`、`B_CALLBACK_EXPIRED`、`B_PAYMENT_AMOUNT_MISMATCH`（均不改状态、不发事件）。
- **order 侧金额校验**：`HandleOrderPaidCmdExe` 比较 `message.amount == order.totalAmount`，不符 → error 日志 + 确认消费（不置 PAID、不重试）。
- **接口**：`POST /api/payments/{payNo}/callback` body `{amount, success, timestamp, sign}`；`scripts/demo.sh` 用 `openssl dgst -sha256 -hmac` 生成签名。

## 验证

```bash
mvn -pl payment-service -am test -Dtest=HmacCallbackSignerTest,PaymentCallbackCmdExeTest,PaymentCallbackConcurrencyTest
mvn -pl order-service -am test -Dtest=HandleOrderPaidCmdExeTest
```

| 用例 | 结果 |
| --- | --- |
| 正确签名 + 金额一致 + success → SUCCESS + 1 条 `ORDER_PAID` | ✅ `PaymentCallbackCmdExeTest.callback_success_publishesOrderPaidEvent` |
| 篡改 payNo / amount / success / timestamp 任一字段 → 验签失败 | ✅ `HmacCallbackSignerTest.tamperedFieldsRejected` |
| 签名错误 → `B_SIGNATURE_INVALID`，不读支付单 | ✅ |
| 时间戳超窗（600s 前）→ `B_CALLBACK_EXPIRED` | ✅ |
| 签名合法但金额与支付单不符 → `B_PAYMENT_AMOUNT_MISMATCH` | ✅ |
| 重复回调（已 SUCCESS）→ 幂等返回，不重复发消息 | ✅ |
| 16 线程并发回调（H2 真实 CAS）→ 状态 SUCCESS + 恰 1 条 `ORDER_PAID` | ✅ `PaymentCallbackConcurrencyTest` |
| 订单消费事件金额不符 → 不置 PAID、不确认库存、确认消费 | ✅ `HandleOrderPaidCmdExeTest.handlePaid_amountMismatchRejected` |
| 支付 vs 超时并发 10 轮 → 每轮只有一方生效 | ✅ `OrderPaidVsTimeoutConcurrencyTest`（C6） |

## 边界（不适用的场景、代价）

- 对称密钥要求渠道与商户共享 secret：泄露即全部失守；生产接真实渠道应改为 RSA/证书验签并做密钥轮换。
- 时间窗内仍可重放（但状态 CAS 保证只生效一次）；要严格防重放需 nonce 去重表。
- mock 渠道的「失败回调」不产生 `ORDER_FAILED` 事件，订单会等超时关单（真实渠道失败后用户可换渠道重新支付）。
- 金额校验只能发现「回调金额 ≠ 本地订单金额」，无法防止渠道侧与实际扣款不一致——需对账（C12）。

## 思考题

1. 为什么验签要放在查库之前？如果反过来会有什么风险？
2. `amount` 放进待签串的意义是什么？只签 `payNo` 会怎样？
3. 如果渠道回调失败（success=false）后用户想重新支付同一订单，现有状态机怎么支持？（提示：新增支付单 / 复用订单）
