package com.lion.orderplatform.inventory.domain.stock;

/** 对账差异状态：OPEN（待处理）→ RESOLVED（已恢复一致）。 */
public enum ReconcileStatus {
    OPEN,
    RESOLVED
}
