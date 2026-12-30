package com.lion.orderplatform.inventory.infrastructure.persistence;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface StockReservationMapper extends BaseMapper<StockReservationDO> {
}
