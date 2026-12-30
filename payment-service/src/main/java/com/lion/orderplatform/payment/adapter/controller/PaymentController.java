package com.lion.orderplatform.payment.adapter.controller;

import com.lion.orderplatform.common.Result;
import com.lion.orderplatform.payment.app.PaymentServiceI;
import com.lion.orderplatform.payment.app.dto.CreatePaymentCmd;
import com.lion.orderplatform.payment.app.dto.PaymentCallbackCmd;
import com.lion.orderplatform.payment.app.dto.PaymentDTO;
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

    private final PaymentServiceI paymentService;

    /** 创建支付单（mock 支付网关，不接真实渠道）。 */
    @PostMapping
    public Result<PaymentDTO> create(@RequestBody CreatePaymentCmd cmd) {
        return Result.ok(paymentService.createPayment(cmd));
    }

    /** 支付回调（模拟第三方支付渠道回调），幂等。 */
    @PostMapping("/{payNo}/callback")
    public Result<PaymentDTO> callback(@PathVariable String payNo,
                                       @RequestParam(defaultValue = "true") boolean success) {
        return Result.ok(paymentService.callback(new PaymentCallbackCmd(payNo, success)));
    }

    @GetMapping("/{payNo}")
    public Result<PaymentDTO> get(@PathVariable String payNo) {
        return Result.ok(paymentService.getByPayNo(payNo));
    }

    @GetMapping
    public Result<List<PaymentDTO>> listByOrder(@RequestParam String orderNo) {
        return Result.ok(paymentService.listByOrderNo(orderNo));
    }
}
