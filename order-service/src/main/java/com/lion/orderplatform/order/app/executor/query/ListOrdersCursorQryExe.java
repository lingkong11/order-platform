package com.lion.orderplatform.order.app.executor.query;

import com.lion.orderplatform.common.BizException;
import com.lion.orderplatform.common.ErrorCode;
import com.lion.orderplatform.order.app.dto.ListOrdersCursorQry;
import com.lion.orderplatform.order.app.dto.OrderCursor;
import com.lion.orderplatform.order.app.dto.OrderAssembler;
import com.lion.orderplatform.order.app.dto.OrderCursorPage;
import com.lion.orderplatform.order.domain.gateway.OrderGateway;
import com.lion.orderplatform.order.domain.order.Order;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Base64;
import java.util.List;

/**
 * 用户订单游标（seek）分页：按 {@code (created_at, id)} 倒序，游标 = base64url("{createdAtEpochMilli}:{id}")。
 *
 * <p>相比 offset 分页：不随页码变慢（无需扫描丢弃前 N 行），翻页不重复不遗漏；
 * 代价是不能跳页，且翻页期间新增的订单不会出现在已翻过的页里。</p>
 */
@Component
@RequiredArgsConstructor
public class ListOrdersCursorQryExe {

    private static final int MAX_PAGE_SIZE = 100;
    private static final String SEP = ":";

    private final OrderGateway orderGateway;

    public OrderCursorPage execute(ListOrdersCursorQry qry) {
        if (qry.userId() == null) {
            throw new BizException(ErrorCode.B_BAD_REQUEST, "userId is required");
        }
        int size = Math.min(Math.max(qry.size(), 1), MAX_PAGE_SIZE);

        LocalDateTime cursorTime = null;
        Long cursorId = null;
        if (qry.cursor() != null && !qry.cursor().isBlank()) {
            OrderCursor decoded = decode(qry.cursor().trim());
            cursorTime = LocalDateTime.ofInstant(Instant.ofEpochMilli(decoded.createdAtMillis()), ZoneId.systemDefault());
            cursorId = decoded.id();
        }

        // 多取 1 条用于判断 hasMore
        List<Order> rows = orderGateway.listByUserAfter(qry.userId(), cursorTime, cursorId, size + 1);
        boolean hasMore = rows.size() > size;
        List<Order> page = hasMore ? rows.subList(0, size) : rows;
        String nextCursor = hasMore && !page.isEmpty() ? encode(page.get(page.size() - 1)) : null;
        return new OrderCursorPage(OrderAssembler.toDTOList(page), nextCursor, hasMore);
    }

    /** 编码：base64url(epochMilli:id)，URL 安全、无填充。 */
    static String encode(Order order) {
        long millis = order.createdAt().atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
        String raw = millis + SEP + order.id();
        return Base64.getUrlEncoder().withoutPadding().encodeToString(raw.getBytes(StandardCharsets.UTF_8));
    }

    static OrderCursor decode(String cursor) {
        try {
            String raw = new String(Base64.getUrlDecoder().decode(cursor), StandardCharsets.UTF_8);
            int idx = raw.indexOf(SEP);
            if (idx <= 0 || idx == raw.length() - 1) {
                throw new IllegalArgumentException("malformed cursor");
            }
            long millis = Long.parseLong(raw.substring(0, idx));
            long id = Long.parseLong(raw.substring(idx + 1));
            return new OrderCursor(millis, id);
        } catch (RuntimeException e) {
            throw new BizException(ErrorCode.B_BAD_REQUEST, "invalid cursor");
        }
    }
}