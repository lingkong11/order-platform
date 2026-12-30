package com.lion.orderplatform.payment.infrastructure.security;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HmacCallbackSignerTest {

    private final HmacCallbackSigner signer = new HmacCallbackSigner("test-secret", 300);

    @Test
    @DisplayName("sign / verifySignature: 相同参数验签通过")
    void signAndVerify() {
        long ts = System.currentTimeMillis() / 1000L;
        String sign = signer.sign("P1", 1000L, true, ts);

        assertTrue(signer.verifySignature("P1", 1000L, true, ts, sign));
        assertTrue(signer.isWithinWindow(ts));
    }

    @Test
    @DisplayName("篡改 payNo / amount / success / timestamp 任一字段 -> 验签失败")
    void tamperedFieldsRejected() {
        long ts = System.currentTimeMillis() / 1000L;
        String sign = signer.sign("P1", 1000L, true, ts);

        assertFalse(signer.verifySignature("P2", 1000L, true, ts, sign));
        assertFalse(signer.verifySignature("P1", 1L, true, ts, sign));
        assertFalse(signer.verifySignature("P1", 1000L, false, ts, sign));
        assertFalse(signer.verifySignature("P1", 1000L, true, ts + 1, sign));
        assertFalse(signer.verifySignature("P1", 1000L, true, ts, null));
    }

    @Test
    @DisplayName("时间窗：超过 300s 判定过期")
    void windowCheck() {
        long now = System.currentTimeMillis() / 1000L;
        assertTrue(signer.isWithinWindow(now - 300));
        assertFalse(signer.isWithinWindow(now - 301));
        assertFalse(signer.isWithinWindow(now + 301));
    }
}
