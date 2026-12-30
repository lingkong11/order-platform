package com.lion.orderplatform.payment.app.executor.query;

import com.lion.orderplatform.common.BizException;
import com.lion.orderplatform.common.ErrorCode;
import com.lion.orderplatform.payment.app.dto.RefundAssembler;
import com.lion.orderplatform.payment.app.dto.RefundDTO;
import com.lion.orderplatform.payment.domain.gateway.RefundGateway;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

/** 按支付单号查询退款单列表。 */
@Component
@RequiredArgsConstructor
public class ListRefundsByPayNoQryExe {

    private final RefundGateway refundGateway;

    public List<RefundDTO> execute(String payNo) {
        if (payNo == null || payNo.isBlank()) {
            throw new BizException(ErrorCode.B_BAD_REQUEST, "payNo is required");
        }
        return RefundAssembler.toDTOList(refundGateway.findByPayNo(payNo));
    }
}
