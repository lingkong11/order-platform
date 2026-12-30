#!/usr/bin/env bash
# 端到端演示：下单 -> 查单 -> 创建支付单 -> 支付回调 -> 确认已支付
# 依赖：docker compose up -d（基础设施）+ gateway + 3 个服务都已启动
# 用法：./scripts/demo.sh [gateway_base_url]
set -euo pipefail

BASE="${1:-http://localhost:8080}"
IDEM_KEY="demo-$(date +%s)"

say() { printf '\n\033[1;36m== %s\033[0m\n' "$*"; }

json_get() { # json_get <json> <python expr on d>
  python3 -c "import sys,json; d=json.load(sys.stdin); print($2)" <<<"$1"
}

say "1. 创建订单（带 Idempotency-Key: $IDEM_KEY）"
ORDER_JSON=$(curl -sS -X POST "$BASE/api/orders" \
  -H "Content-Type: application/json" \
  -H "Idempotency-Key: $IDEM_KEY" \
  -d '{"userId":1001,"items":[{"skuId":1001,"skuName":"iPhone 16 128G","price":599900,"qty":2}]}')
echo "$ORDER_JSON" | python3 -m json.tool
ORDER_NO=$(json_get "$ORDER_JSON" "d['data']['orderNo']")
TOTAL=$(json_get "$ORDER_JSON" "d['data']['totalAmount']")

say "2. 重复提交同一 Idempotency-Key（应返回同一订单，不重复创建）"
curl -sS -X POST "$BASE/api/orders" \
  -H "Content-Type: application/json" \
  -H "Idempotency-Key: $IDEM_KEY" \
  -d '{"userId":1001,"items":[{"skuId":1001,"skuName":"iPhone 16 128G","price":599900,"qty":2}]}' \
  | python3 -c "import sys,json; d=json.load(sys.stdin)['data']; print('orderNo =', d['orderNo'], '| status =', d['status'])"

say "3. 查询订单 $ORDER_NO"
curl -sS "$BASE/api/orders/$ORDER_NO" | python3 -m json.tool

say "4. 查询库存（预扣后应减少 2）"
curl -sS "$BASE/api/inventory/1001" | python3 -m json.tool

say "5. 创建支付单"
PAY_JSON=$(curl -sS -X POST "$BASE/api/payments" \
  -H "Content-Type: application/json" \
  -d "{\"orderNo\":\"$ORDER_NO\",\"amount\":$TOTAL}")
echo "$PAY_JSON" | python3 -m json.tool
PAY_NO=$(json_get "$PAY_JSON" "d['data']['payNo']")

say "6. 支付回调（模拟渠道成功通知，HMAC-SHA256 签名）"
TS=$(date +%s)
CALLBACK_SECRET="order-platform-demo-callback-secret"
SIGN=$(printf '%s' "$PAY_NO|$TOTAL|true|$TS" | openssl dgst -sha256 -hmac "$CALLBACK_SECRET" | awk '{print $NF}')
curl -sS -X POST "$BASE/api/payments/$PAY_NO/callback" \
  -H "Content-Type: application/json" \
  -d "{\"amount\":$TOTAL,\"success\":true,\"timestamp\":$TS,\"sign\":\"$SIGN\"}" | python3 -m json.tool

say "7. 等待消息投递 / 消费（3 秒）后查询订单（应为 PAID）"
sleep 3
curl -sS "$BASE/api/orders/$ORDER_NO" | python3 -m json.tool

say "8. 全额退款（带 Idempotency-Key）"
curl -sS -X POST "$BASE/api/payments/$PAY_NO/refunds" \
  -H "Content-Type: application/json" \
  -H "Idempotency-Key: refund-$PAY_NO" \
  -d "{\"amount\":$TOTAL,\"reason\":\"demo refund\"}" | python3 -m json.tool

say "9. 等待消息投递 / 消费（3 秒）后查询订单（应为 REFUNDED）与库存（应回补）"
sleep 3
curl -sS "$BASE/api/orders/$ORDER_NO" | python3 -m json.tool
curl -sS "$BASE/api/inventory/1001" | python3 -m json.tool

say "演示结束：orderNo=$ORDER_NO payNo=$PAY_NO"
