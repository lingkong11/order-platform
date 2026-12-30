package com.lion.orderplatform.common.outbox;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** 本地消息表（Transactional Outbox）：与业务数据同事务写入，由定时任务异步投递。 */
@Data
@TableName("t_outbox")
public class OutboxEntity {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String messageId;
    private String topic;
    private String payload;
    /** {@link com.lion.orderplatform.common.enums.OutboxStatus} */
    private String status;
    private Integer retryCount;
    private LocalDateTime nextRetryAt;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
