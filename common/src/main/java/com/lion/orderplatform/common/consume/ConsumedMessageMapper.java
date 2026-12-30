package com.lion.orderplatform.common.consume;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface ConsumedMessageMapper extends BaseMapper<ConsumedMessageEntity> {
}
