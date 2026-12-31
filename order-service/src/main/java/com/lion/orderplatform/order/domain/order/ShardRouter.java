package com.lion.orderplatform.order.domain.order;

import com.lion.orderplatform.common.SnowflakeIdGenerator;

/**
 * 分片路由（最小实现，纯函数无框架依赖）：按 {@code user_id} 分 64 个分片。
 *
 * <p>订单号内嵌 2 位分片位，格式 {@code O<两位分片号>-<雪花ID>}（例 {@code O07-1234567890123}），
 * 这样按订单号点查时无需 userId 也能直接路由到分片；旧格式订单号（{@code O123...}）解析不出分片，返回 null，
 * 调用方降级为按 userId 路由或广播查询。</p>
 *
 * <p>设计文档见 {@code docs/sharding.md}、案例 {@code docs/cases/C12-order-no-and-sharding.md}。</p>
 */
public final class ShardRouter {

    public static final int SHARD_COUNT = 64;
    private static final String PREFIX = "O";

    private ShardRouter() {
    }

    /** 用户 → 分片：floorMod 保证负数 userId 也能落到合法范围。 */
    public static int shardOfUser(long userId) {
        return (int) Math.floorMod(userId, SHARD_COUNT);
    }

    /** 生成带分片位的订单号：{@code O<两位分片>-<雪花ID>}。 */
    public static String newOrderNo(long userId) {
        return PREFIX + String.format(java.util.Locale.ROOT, "%02d", shardOfUser(userId)) + "-" + SnowflakeIdGenerator.id();
    }

    /**
     * 从订单号解析分片号；不是「带分片位」的新格式时返回 {@code null}（旧格式 / 非法输入）。
     */
    public static Integer shardOfOrderNo(String orderNo) {
        if (orderNo == null || orderNo.length() < 5) {
            return null;
        }
        if (orderNo.charAt(0) != 'O' || orderNo.charAt(3) != '-') {
            return null;
        }
        char hi = orderNo.charAt(1);
        char lo = orderNo.charAt(2);
        if (!Character.isDigit(hi) || !Character.isDigit(lo)) {
            return null;
        }
        int shard = (hi - '0') * 10 + (lo - '0');
        if (shard >= SHARD_COUNT) {
            return null;
        }
        for (int i = 4; i < orderNo.length(); i++) {
            if (!Character.isDigit(orderNo.charAt(i))) {
                return null;
            }
        }
        return shard;
    }

    /**
     * 路由一个查询：优先从订单号解析分片（点查场景），解析不出按 userId；两者都没有则抛异常（调用方应改为广播）。
     */
    public static int route(String orderNo, Long userId) {
        Integer fromOrderNo = shardOfOrderNo(orderNo);
        if (fromOrderNo != null) {
            return fromOrderNo;
        }
        if (userId != null) {
            return shardOfUser(userId);
        }
        throw new IllegalArgumentException("Cannot route without shard info: orderNo=" + orderNo + ", userId=" + userId);
    }
}
