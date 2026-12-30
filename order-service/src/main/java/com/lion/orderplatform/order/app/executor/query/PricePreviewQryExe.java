package com.lion.orderplatform.order.app.executor.query;

import com.lion.orderplatform.common.BizException;
import com.lion.orderplatform.common.ErrorCode;
import com.lion.orderplatform.order.app.dto.CreateOrderCmd;
import com.lion.orderplatform.order.app.dto.PricePreviewDTO;
import com.lion.orderplatform.order.app.dto.PricePreviewQry;
import com.lion.orderplatform.order.domain.coupon.CouponStatus;
import com.lion.orderplatform.order.domain.coupon.UserCoupon;
import com.lion.orderplatform.order.domain.gateway.UserCouponGateway;
import com.lion.orderplatform.order.domain.order.Money;
import com.lion.orderplatform.order.domain.order.OrderItem;
import com.lion.orderplatform.order.domain.order.PriceCalculator;
import com.lion.orderplatform.order.domain.order.Pricing;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * 价格试算：与下单共用 {@link PriceCalculator}；券不可用时不报错，按不带券计算并标记 couponUsable=false。
 */
@Component
@RequiredArgsConstructor
public class PricePreviewQryExe {

    private final UserCouponGateway userCouponGateway;

    public PricePreviewDTO execute(PricePreviewQry qry) {
        if (qry == null || qry.items() == null || qry.items().isEmpty()) {
            throw new BizException(ErrorCode.B_BAD_REQUEST, "items are required");
        }
        List<OrderItem> items = new ArrayList<>();
        for (CreateOrderCmd.OrderItemCmd i : qry.items()) {
            if (i == null || i.skuId() == null || i.qty() == null || i.qty() <= 0 || i.price() == null || i.price() < 0) {
                throw new BizException(ErrorCode.B_BAD_REQUEST, "invalid order item");
            }
            items.add(new OrderItem(i.skuId(), i.skuName(), Money.of(i.price()), i.qty()));
        }
        long original = items.stream().mapToLong(i -> i.subtotal().cents()).sum();

        UserCoupon coupon = null;
        boolean couponUsable = true;
        if (qry.userCouponId() != null) {
            couponUsable = false;
            if (qry.userId() != null) {
                UserCoupon candidate = userCouponGateway.find(qry.userCouponId());
                if (candidate != null && candidate.isUsableBy(qry.userId(), original, LocalDateTime.now())) {
                    coupon = candidate;
                    couponUsable = true;
                }
            }
        }

        Pricing pricing = new PriceCalculator().calculate(items, coupon == null ? null
                : new PriceCalculator.CouponSpec(coupon.amount(), coupon.threshold()));
        List<PricePreviewDTO.Line> lines = new ArrayList<>();
        for (int i = 0; i < items.size(); i++) {
            long subtotal = items.get(i).subtotal().cents();
            long discount = pricing.itemDiscounts().get(i);
            lines.add(new PricePreviewDTO.Line(items.get(i).skuId(), subtotal, discount, subtotal - discount));
        }
        return new PricePreviewDTO(pricing.originalAmount(), pricing.fullReduction(), pricing.couponDiscount(),
                pricing.discountAmount(), pricing.payableAmount(), couponUsable, lines);
    }
}
