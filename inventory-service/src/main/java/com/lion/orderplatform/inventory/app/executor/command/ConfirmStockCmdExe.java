package com.lion.orderplatform.inventory.app.executor.command;

import com.lion.orderplatform.common.BizException;
import com.lion.orderplatform.common.ErrorCode;
import com.lion.orderplatform.inventory.domain.gateway.StockReservationGateway;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** 确认预扣（支付成功）：RESERVED → CONFIRMED，幂等。 */
@Component
@RequiredArgsConstructor
public class ConfirmStockCmdExe {

    private final StockReservationGateway reservationGateway;

    @Transactional(rollbackFor = Exception.class)
    public void execute(String orderNo) {
        if (orderNo == null || orderNo.isBlank()) {
            throw new BizException(ErrorCode.B_BAD_REQUEST, "orderNo is required");
        }
        int updated = reservationGateway.confirmReserved(orderNo);
        if (updated == 0 && reservationGateway.countByOrderNo(orderNo) == 0) {
            throw new BizException(ErrorCode.B_RESERVATION_NOT_FOUND);
        }
        // updated == 0 且记录存在：已经 CONFIRMED（或 RELEASED）-> 幂等返回
    }
}
