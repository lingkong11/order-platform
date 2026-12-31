package com.lion.orderplatform.order.infrastructure.client;

import feign.RequestInterceptor;
import feign.RequestTemplate;
import org.slf4j.MDC;
import org.springframework.stereotype.Component;

/**
 * Feign 透传 TraceId：把当前请求 MDC 中的 traceId 带入下游请求头 X-Trace-Id。
 */
@Component
public class TraceIdFeignInterceptor implements RequestInterceptor {

    @Override
    public void apply(RequestTemplate template) {
        String traceId = MDC.get("traceId");
        if (traceId != null && !traceId.isBlank()) {
            template.header("X-Trace-Id", traceId);
        }
    }
}
