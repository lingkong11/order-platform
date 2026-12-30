package com.lion.orderplatform.order.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.lion.orderplatform.order.entity.IdempotentEntity;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface IdempotentMapper extends BaseMapper<IdempotentEntity> {
}
