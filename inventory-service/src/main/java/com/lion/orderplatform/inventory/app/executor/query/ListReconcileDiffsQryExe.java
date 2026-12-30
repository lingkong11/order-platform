package com.lion.orderplatform.inventory.app.executor.query;

import com.lion.orderplatform.inventory.app.dto.ReconcileDiffDTO;
import com.lion.orderplatform.inventory.domain.gateway.ReconcileGateway;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

/** 查询对账差异（按更新时间倒序）。 */
@Component
@RequiredArgsConstructor
public class ListReconcileDiffsQryExe {

    private final ReconcileGateway reconcileGateway;

    public List<ReconcileDiffDTO> execute() {
        return reconcileGateway.findAll().stream()
                .map(d -> new ReconcileDiffDTO(d.id(), d.bizType(), d.bizId(), d.expected(), d.actual(),
                        d.diff(), d.status().name(), d.createdAt(), d.updatedAt()))
                .toList();
    }
}
