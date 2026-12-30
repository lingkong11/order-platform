package com.lion.orderplatform.inventory.app.impl;

import com.lion.orderplatform.inventory.app.InventoryServiceI;
import com.lion.orderplatform.inventory.app.dto.ReserveStockCmd;
import com.lion.orderplatform.inventory.app.dto.ReconcileDiffDTO;
import com.lion.orderplatform.inventory.app.dto.StockDTO;
import com.lion.orderplatform.inventory.app.executor.command.ReconcileStockCmdExe;
import com.lion.orderplatform.inventory.app.executor.query.ListReconcileDiffsQryExe;
import com.lion.orderplatform.inventory.app.executor.command.ConfirmStockCmdExe;
import com.lion.orderplatform.inventory.app.executor.command.ReleaseStockCmdExe;
import com.lion.orderplatform.inventory.app.executor.command.RestockStockCmdExe;
import com.lion.orderplatform.inventory.app.executor.command.ReserveStockCmdExe;
import com.lion.orderplatform.inventory.app.executor.query.GetStockQryExe;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.List;

/** 应用服务薄壳：只做用例转发。 */
@Service
@RequiredArgsConstructor
public class InventoryServiceImpl implements InventoryServiceI {

    private final ReserveStockCmdExe reserveStockCmdExe;
    private final ConfirmStockCmdExe confirmStockCmdExe;
    private final ReleaseStockCmdExe releaseStockCmdExe;
    private final RestockStockCmdExe restockStockCmdExe;
    private final GetStockQryExe getStockQryExe;
    private final ReconcileStockCmdExe reconcileStockCmdExe;
    private final ListReconcileDiffsQryExe listReconcileDiffsQryExe;

    @Override
    public void reserve(ReserveStockCmd cmd) {
        reserveStockCmdExe.execute(cmd);
    }

    @Override
    public void confirm(String orderNo) {
        confirmStockCmdExe.execute(orderNo);
    }

    @Override
    public void release(String orderNo) {
        releaseStockCmdExe.execute(orderNo);
    }

    @Override
    public void restock(String orderNo) {
        restockStockCmdExe.execute(orderNo);
    }

    @Override
    public StockDTO getStock(Long skuId) {
        return getStockQryExe.execute(skuId);
    }

    @Override
    public void reconcileStock() {
        reconcileStockCmdExe.execute();
    }

    @Override
    public List<ReconcileDiffDTO> listReconcileDiffs() {
        return listReconcileDiffsQryExe.execute();
    }
}
