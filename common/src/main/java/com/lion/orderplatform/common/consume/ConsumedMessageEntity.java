package com.lion.orderplatform.common.consume;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** 已消费消息表：以 messageId 为主键实现消费幂等（至少一次投递 + 幂等消费 = 效果一次）。 */
@Data
@TableName("t_consumed_message")
public class ConsumedMessageEntity {

    @TableId(type = IdType.INPUT)
    private String messageId;

    private String topic;
    private LocalDateTime consumedAt;
}
