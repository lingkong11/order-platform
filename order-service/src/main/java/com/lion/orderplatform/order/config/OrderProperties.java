package com.lion.orderplatform.order.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Data
@Component
@ConfigurationProperties(prefix = "order")
public class OrderProperties {

    /** 未支付订单的过期时间（分钟）。生产 30，演示可调小。 */
    private int expireMinutes = 30;

    private Outbox outbox = new Outbox();

    @Data
    public static class Outbox {
        private int maxRetry = 5;
        private int baseBackoffSeconds = 5;
        private long relayIntervalMs = 2000;
    }
}
