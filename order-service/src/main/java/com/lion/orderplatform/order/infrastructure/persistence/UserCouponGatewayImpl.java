package com.lion.orderplatform.order.infrastructure.persistence;

import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.lion.orderplatform.order.domain.coupon.CouponStatus;
import com.lion.orderplatform.order.domain.coupon.UserCoupon;
import com.lion.orderplatform.order.domain.gateway.UserCouponGateway;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;

/**
 * {@link UserCouponGateway} 实现：t_user_coupon。核销与退券都是条件更新（CAS）。
 */
@Repository
@RequiredArgsConstructor
public class UserCouponGatewayImpl implements UserCouponGateway {

    private final UserCouponMapper userCouponMapper;

    @Override
    public UserCoupon find(Long id) {
        UserCouponDO entity = userCouponMapper.selectById(id);
        if (entity == null) {
            return null;
        }
        return new UserCoupon(
                entity.getId(),
                entity.getCouponId(),
                entity.getUserId(),
                entity.getAmount(),
                entity.getThreshold(),
                CouponStatus.valueOf(entity.getStatus()),
                entity.getUsedOrderNo(),
                entity.getExpireAt());
    }

    @Override
    public boolean markUsed(Long id, Long userId, String orderNo) {
        LocalDateTime now = LocalDateTime.now();
        int updated = userCouponMapper.update(null, new LambdaUpdateWrapper<UserCouponDO>()
                .eq(UserCouponDO::getId, id)
                .eq(UserCouponDO::getUserId, userId)
                .eq(UserCouponDO::getStatus, CouponStatus.UNUSED.name())
                .set(UserCouponDO::getStatus, CouponStatus.USED.name())
                .set(UserCouponDO::getUsedOrderNo, orderNo)
                .set(UserCouponDO::getUsedAt, now)
                .set(UserCouponDO::getUpdatedAt, now));
        return updated == 1;
    }

    @Override
    public boolean releaseByOrderNo(String orderNo) {
        int updated = userCouponMapper.update(null, new LambdaUpdateWrapper<UserCouponDO>()
                .eq(UserCouponDO::getUsedOrderNo, orderNo)
                .eq(UserCouponDO::getStatus, CouponStatus.USED.name())
                .set(UserCouponDO::getStatus, CouponStatus.UNUSED.name())
                .set(UserCouponDO::getUsedOrderNo, null)
                .set(UserCouponDO::getUsedAt, null)
                .set(UserCouponDO::getUpdatedAt, LocalDateTime.now()));
        return updated == 1;
    }
}
