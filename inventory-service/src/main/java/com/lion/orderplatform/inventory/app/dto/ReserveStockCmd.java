package com.lion.orderplatform.inventory.app.dto;

import com.lion.orderplatform.common.dto.ReserveRequest;

import java.util.List;

/** 预扣库存命令（HTTP 契约 {@link ReserveRequest} 转换而来）。 */
public record ReserveStockCmd(String orderNo, List<ReserveItem> items) {

    public record ReserveItem(Long skuId, Integer qty) {
    }

    public static ReserveStockCmd from(ReserveRequest request) {
        if (request == null) {
            return new ReserveStockCmd(null, null);
        }
        List<ReserveItem> items = request.items() == null ? null
                : request.items().stream()
                .map(i -> i == null ? null : new ReserveItem(i.skuId(), i.qty()))
                .toList();
        return new ReserveStockCmd(request.orderNo(), items);
    }
}
