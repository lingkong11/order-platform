package com.lion.orderplatform.order.adapter.trace;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TraceIdFilterTest {

    private final TraceIdFilter filter = new TraceIdFilter();

    @Test
    @DisplayName("请求头带 X-Trace-Id：写入 MDC、响应头回写、请求结束后清理")
    void propagatesIncomingTraceId() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/orders/O1");
        request.addHeader("X-Trace-Id", "trace-abc");
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicReference<String> mdcInChain = new AtomicReference<>();
        FilterChain chain = (ServletRequest req, ServletResponse res) -> mdcInChain.set(MDC.get("traceId"));

        filter.doFilter(request, response, chain);

        assertEquals("trace-abc", mdcInChain.get());
        assertEquals("trace-abc", response.getHeader("X-Trace-Id"));
        assertNull(MDC.get("traceId"), "MDC must be cleared after request");
    }

    @Test
    @DisplayName("请求头缺失：生成非空 TraceId 并写入 MDC 与响应头")
    void generatesTraceIdWhenMissing() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/orders");
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicReference<String> mdcInChain = new AtomicReference<>();
        FilterChain chain = (ServletRequest req, ServletResponse res) -> mdcInChain.set(MDC.get("traceId"));

        filter.doFilter(request, response, chain);

        assertNotNull(mdcInChain.get());
        assertTrue(mdcInChain.get().length() >= 8);
        assertEquals(mdcInChain.get(), response.getHeader("X-Trace-Id"));
        assertNull(MDC.get("traceId"));
    }
}
