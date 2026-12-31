package com.lion.orderplatform.payment.adapter.controller;

import com.lion.orderplatform.common.BizException;
import com.lion.orderplatform.common.ErrorCode;
import com.lion.orderplatform.common.Result;
import com.lion.orderplatform.payment.app.PaymentServiceI;
import com.lion.orderplatform.payment.app.dto.CreatePaymentCmd;
import com.lion.orderplatform.payment.app.dto.PaymentCallbackCmd;
import com.lion.orderplatform.payment.app.dto.PaymentDTO;
import com.lion.orderplatform.payment.app.dto.RefundDTO;
import com.lion.orderplatform.payment.app.dto.RefundPaymentCmd;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/payments")
@RequiredArgsConstructor
public class PaymentController {

    private final PaymentServiceI paymentService;
    private final MeterRegistry meterRegistry;

    /** 创建支付单（mock 支付网关，不接真实渠道）。 */
    @PostMapping
    public Result<PaymentDTO> create(@RequestBody CreatePaymentCmd cmd) {
        return Result.ok(paymentService.createPayment(cmd));
    }

    /** 支付回调（模拟第三方支付渠道回调）：需带合法签名、金额与时间戳，幂等。 */
    @PostMapping("/{payNo}/callback")
    public Result<PaymentDTO> callback(@PathVariable String payNo, @RequestBody CallbackRequest body) {
        PaymentDTO dto = paymentService.callback(new PaymentCallbackCmd(
                payNo, body.success() == null || body.success(), body.amount(), body.timestamp(), body.sign()));
        meterRegistry.counter("payment.callback", "result", dto.status()).increment();
        return Result.ok(dto);
    }

    @GetMapping("/{payNo}")
    public Result<PaymentDTO> get(@PathVariable String payNo) {
        return Result.ok(paymentService.getByPayNo(payNo));
    }

    @GetMapping
    public Result<List<PaymentDTO>> listByOrder(@RequestParam String orderNo) {
        return Result.ok(paymentService.listByOrderNo(orderNo));
    }

    /** 退款（全额 / 部分）。带 Idempotency-Key 时同一 key 只创建一笔退款单。 */
    @PostMapping("/{payNo}/refunds")
    public Result<RefundDTO> refund(@PathVariable String payNo,
                                    @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
                                    @RequestBody RefundRequest body) {
        try {
            RefundDTO dto = paymentService.refund(new RefundPaymentCmd(payNo, body.amount(), body.reason(), idempotencyKey));
            meterRegistry.counter("payment.refund", "result", "success").increment();
            return Result.ok(dto);
        } catch (DuplicateKeyException e) {
            if (idempotencyKey != null && !idempotencyKey.isBlank()) {
                RefundDTO existing = paymentService.getRefundByIdemKey(payNo, idempotencyKey.trim());
                if (existing != null) {
                    return Result.ok(existing);
                }
            }
            throw new BizException(ErrorCode.B_IDEMPOTENT_CONFLICT);
        }
    }

    @GetMapping("/{payNo}/refunds")
    public Result<List<RefundDTO>> listRefunds(@PathVariable String payNo) {
        return Result.ok(paymentService.listRefunds(payNo));
    }

    /** 支付回调请求体（mock 渠道）。 */
    public record CallbackRequest(Long amount, Boolean success, Long timestamp, String sign) {
    }

    /** 退款请求体。 */
    public record RefundRequest(Long amount, String reason) {
    }
}
