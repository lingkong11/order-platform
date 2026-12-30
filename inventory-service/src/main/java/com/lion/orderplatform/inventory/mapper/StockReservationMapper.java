package com.lion.orderplatform.inventory.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.lion.orderplatform.inventory.entity.StockReservationEntity;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface StockReservationMapper extends BaseMapper<StockReservationEntity> {
}
