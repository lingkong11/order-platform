package com.lion.orderplatform.payment.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.lion.orderplatform.payment.entity.PaymentEntity;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface PaymentMapper extends BaseMapper<PaymentEntity> {
}
