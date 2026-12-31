package com.lion.orderplatform.order.infrastructure.client;

import feign.RequestTemplate;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

class TraceIdFeignInterceptorTest {

    private final TraceIdFeignInterceptor interceptor = new TraceIdFeignInterceptor();

    @AfterEach
    void clearMdc() {
        MDC.clear();
    }

    @Test
    @DisplayName("MDC 有 traceId -> 下游请求头带 X-Trace-Id")
    void propagatesTraceId() {
        MDC.put("traceId", "t1");
        RequestTemplate template = new RequestTemplate();

        interceptor.apply(template);

        assertNotNull(template.headers().get("X-Trace-Id"));
        assertEquals("t1", template.headers().get("X-Trace-Id").iterator().next());
    }

    @Test
    @DisplayName("MDC 无 traceId -> 不添加请求头")
    void skipsWhenAbsent() {
        RequestTemplate template = new RequestTemplate();

        interceptor.apply(template);

        assertNull(template.headers().get("X-Trace-Id"));
    }
}
