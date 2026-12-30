package com.lion.orderplatform.payment.controller;

import com.lion.orderplatform.common.Result;
import com.lion.orderplatform.common.dto.CreatePaymentRequest;
import com.lion.orderplatform.common.dto.PaymentResponse;
import com.lion.orderplatform.payment.service.PaymentService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/payments")
@RequiredArgsConstructor
public class PaymentController {

    private final PaymentService paymentService;

    /** 创建支付单（mock 支付网关，不接真实渠道）。 */
    @PostMapping
    public Result<PaymentResponse> create(@RequestBody CreatePaymentRequest request) {
        return Result.ok(paymentService.createPayment(request));
    }

    /** 支付回调（模拟第三方支付渠道回调），幂等。 */
    @PostMapping("/{payNo}/callback")
    public Result<PaymentResponse> callback(@PathVariable String payNo,
                                            @RequestParam(defaultValue = "true") boolean success) {
        return Result.ok(paymentService.callback(payNo, success));
    }

    @GetMapping("/{payNo}")
    public Result<PaymentResponse> get(@PathVariable String payNo) {
        return Result.ok(paymentService.getByPayNo(payNo));
    }

    @GetMapping
    public Result<List<PaymentResponse>> listByOrder(@RequestParam String orderNo) {
        return Result.ok(paymentService.listByOrderNo(orderNo));
    }
}
