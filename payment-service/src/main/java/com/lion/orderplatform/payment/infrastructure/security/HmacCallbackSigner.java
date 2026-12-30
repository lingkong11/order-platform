package com.lion.orderplatform.payment.infrastructure.security;

import com.lion.orderplatform.payment.domain.gateway.CallbackSignerGateway;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;

/**
 * 支付回调签名：{@code sign = hex(HMAC-SHA256(secret, payNo|amount|success|timestamp))}，常量时间比较；时间窗默认 ±300s。
 */
@Component
public class HmacCallbackSigner implements CallbackSignerGateway {

    private static final String ALGORITHM = "HmacSHA256";

    private final byte[] secret;
    private final long windowSeconds;

    public HmacCallbackSigner(@Value("${payment.callback.secret}") String secret,
                              @Value("${payment.callback.window-seconds:300}") long windowSeconds) {
        this.secret = secret.getBytes(StandardCharsets.UTF_8);
        this.windowSeconds = windowSeconds;
    }

    /** 生成签名（演示脚本与测试用；真实渠道侧用同一算法与密钥生成）。 */
    public String sign(String payNo, long amount, boolean success, long timestampSeconds) {
        try {
            Mac mac = Mac.getInstance(ALGORITHM);
            mac.init(new SecretKeySpec(secret, ALGORITHM));
            String payload = payNo + "|" + amount + "|" + success + "|" + timestampSeconds;
            return HexFormat.of().formatHex(mac.doFinal(payload.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException("Failed to sign payment callback", e);
        }
    }

    @Override
    public boolean isWithinWindow(long timestampSeconds) {
        long nowSeconds = System.currentTimeMillis() / 1000L;
        return Math.abs(nowSeconds - timestampSeconds) <= windowSeconds;
    }

    @Override
    public boolean verifySignature(String payNo, long amount, boolean success, long timestampSeconds, String sign) {
        if (sign == null) {
            return false;
        }
        String expected = sign(payNo, amount, success, timestampSeconds);
        return MessageDigest.isEqual(
                expected.getBytes(StandardCharsets.UTF_8),
                sign.getBytes(StandardCharsets.UTF_8));
    }
}
