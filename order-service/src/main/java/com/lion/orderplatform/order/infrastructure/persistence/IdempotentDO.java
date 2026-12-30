package com.lion.orderplatform.order.infrastructure.persistence;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** t_idempotent 数据对象：主键即 Idempotency-Key，resultRef 指向已创建的订单号。 */
@Data
@TableName("t_idempotent")
public class IdempotentDO {

    @TableId(type = IdType.INPUT)
    private String idemKey;

    private String bizType;
    private String resultRef;
    private LocalDateTime createdAt;
}
