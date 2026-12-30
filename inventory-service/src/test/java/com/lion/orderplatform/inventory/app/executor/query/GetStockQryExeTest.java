package com.lion.orderplatform.inventory.app.executor.query;

import com.lion.orderplatform.common.BizException;
import com.lion.orderplatform.common.ErrorCode;
import com.lion.orderplatform.inventory.app.dto.StockDTO;
import com.lion.orderplatform.inventory.domain.gateway.StockGateway;
import com.lion.orderplatform.inventory.domain.stock.Stock;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class GetStockQryExeTest {

    @Mock
    private StockGateway stockGateway;

    private GetStockQryExe exe;

    @BeforeEach
    void setUp() {
        exe = new GetStockQryExe(stockGateway);
    }

    @Test
    @DisplayName("getStock: 返回可用库存")
    void getStock_returnsStock() {
        when(stockGateway.findById(1L)).thenReturn(new Stock(1L, "SKU-1", 10, 8));

        StockDTO dto = exe.execute(1L);

        assertEquals(8, dto.availableStock());
        assertEquals(10, dto.totalStock());
        assertEquals("SKU-1", dto.skuName());
    }

    @Test
    @DisplayName("getStock: SKU 不存在 -> B_STOCK_NOT_FOUND")
    void getStock_notFound() {
        when(stockGateway.findById(99L)).thenReturn(null);

        BizException ex = assertThrows(BizException.class, () -> exe.execute(99L));

        assertEquals(ErrorCode.B_STOCK_NOT_FOUND.getCode(), ex.getCode());
    }
}
