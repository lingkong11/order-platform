package com.lion.orderplatform.order.adapter.ratelimit;

import com.alibaba.csp.sentinel.Entry;
import com.alibaba.csp.sentinel.SphU;
import com.alibaba.csp.sentinel.slots.block.BlockException;
import com.alibaba.csp.sentinel.slots.block.RuleConstant;
import com.alibaba.csp.sentinel.slots.block.flow.FlowRule;
import com.alibaba.csp.sentinel.slots.block.flow.FlowRuleManager;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * 下单接口限流（Sentinel 进程内 QPS 规则，无需 dashboard）：资源 {@code order:create}。
 * 被限流时快速失败，由 Controller 翻译为 B_RATE_LIMITED（HTTP 429）。
 *
 * <p>Sentinel 的规则表是 JVM 级全局静态状态：{@code FlowRuleManager.loadRules(list)} 是**整体替换**，
 * 所以多个限流器（多个资源）共存时必须按资源名合并规则，不能各自 loadRules 覆盖别人。
 * 单元测试用独立资源名（{@link #forResource(String, double)}）隔离计数。</p>
 */
@Component
public class CreateOrderRateLimiter {

    public static final String RESOURCE = "order:create";
    private static final Logger log = LoggerFactory.getLogger(CreateOrderRateLimiter.class);

    private final String resource;

    @Autowired
    public CreateOrderRateLimiter(@Value("${order.rate-limit.create-qps:100}") double qps) {
        this(RESOURCE, qps);
    }

    private CreateOrderRateLimiter(String resource, double qps) {
        this.resource = resource;
        FlowRule rule = new FlowRule();
        rule.setResource(resource);
        rule.setGrade(RuleConstant.FLOW_GRADE_QPS);
        rule.setCount(qps);
        rule.setControlBehavior(RuleConstant.CONTROL_BEHAVIOR_DEFAULT);
        register(rule);
        log.info("Rate limit loaded: resource={}, qps={}", resource, qps);
    }

    /** 按资源名合并注册：替换同资源旧规则，保留其他资源的规则。 */
    private static synchronized void register(FlowRule rule) {
        List<FlowRule> rules = new ArrayList<>(FlowRuleManager.getRules());
        rules.removeIf(r -> rule.getResource().equals(r.getResource()));
        rules.add(rule);
        FlowRuleManager.loadRules(rules);
    }

    /** 仅测试用：用独立资源名构造，避免 Sentinel 全局规则/统计跨用例共享。 */
    public static CreateOrderRateLimiter forResource(String resource, double qps) {
        return new CreateOrderRateLimiter(resource, qps);
    }

    /** @return true = 放行；false = 被限流（快速失败） */
    public boolean tryAcquire() {
        Entry entry = null;
        try {
            entry = SphU.entry(resource);
            return true;
        } catch (BlockException e) {
            return false;
        } finally {
            if (entry != null) {
                entry.exit();
            }
        }
    }
}