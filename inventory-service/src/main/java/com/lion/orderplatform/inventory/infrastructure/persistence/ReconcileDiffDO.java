package com.lion.orderplatform.inventory.infrastructure.persistence;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** t_reconcile_diff 数据对象：uk(biz_type, biz_id) 每个业务键一条。 */
@Data
@TableName("t_reconcile_diff")
public class ReconcileDiffDO {

    @TableId(type = IdType.INPUT)
    private Long id;

    private String bizType;
    private String bizId;
    private Long expected;
    private Long actual;
    private Long diff;
    /** OPEN / RESOLVED */
    private String status;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
