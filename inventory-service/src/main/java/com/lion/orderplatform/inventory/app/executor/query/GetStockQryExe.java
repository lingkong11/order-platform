package com.lion.orderplatform.inventory.app.executor.query;

import com.lion.orderplatform.common.BizException;
import com.lion.orderplatform.common.ErrorCode;
import com.lion.orderplatform.inventory.app.dto.StockDTO;
import com.lion.orderplatform.inventory.domain.gateway.StockGateway;
import com.lion.orderplatform.inventory.domain.stock.Stock;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** 查询库存（总库存 / 可用库存）。 */
@Component
@RequiredArgsConstructor
public class GetStockQryExe {

    private final StockGateway stockGateway;

    public StockDTO execute(Long skuId) {
        Stock stock = stockGateway.findById(skuId);
        if (stock == null) {
            throw new BizException(ErrorCode.B_STOCK_NOT_FOUND);
        }
        return new StockDTO(stock.skuId(), stock.skuName(), stock.totalStock(), stock.availableStock());
    }
}
