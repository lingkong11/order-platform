package com.lion.orderplatform.order.infrastructure.persistence;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** t_order_status_log 数据对象：一次成功的状态迁移一行。 */
@Data
@TableName("t_order_status_log")
public class OrderStatusLogDO {

    @TableId(type = IdType.INPUT)
    private Long id;

    private String orderNo;
    /** 变更前状态名；首次创建时可为 NULL */
    private String fromStatus;
    private String toStatus;
    /** CREATE / PAYMENT / USER_CANCEL / TIMEOUT */
    private String reason;
    private LocalDateTime createdAt;
}
