package com.lion.orderplatform.payment.app.executor.query;

import com.lion.orderplatform.payment.app.dto.RefundAssembler;
import com.lion.orderplatform.payment.app.dto.RefundDTO;
import com.lion.orderplatform.payment.domain.gateway.RefundGateway;
import com.lion.orderplatform.payment.domain.payment.Refund;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** 幂等键冲突后按 (payNo, idemKey) 重查退款单（无则返回 null）。 */
@Component
@RequiredArgsConstructor
public class GetRefundByIdemKeyQryExe {

    private final RefundGateway refundGateway;

    public RefundDTO execute(String payNo, String idemKey) {
        if (payNo == null || idemKey == null || idemKey.isBlank()) {
            return null;
        }
        Refund refund = refundGateway.findByPayNoAndIdemKey(payNo, idemKey.trim());
        return refund == null ? null : RefundAssembler.toDTO(refund);
    }
}
