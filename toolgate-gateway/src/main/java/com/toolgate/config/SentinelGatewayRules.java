package com.toolgate.config;

import com.alibaba.csp.sentinel.adapter.gateway.common.rule.GatewayFlowRule;
import com.alibaba.csp.sentinel.adapter.gateway.common.rule.GatewayRuleManager;
import org.springframework.context.annotation.Configuration;

import jakarta.annotation.PostConstruct;
import java.util.Set;

/**
 * 网关路由级的默认限流，保护后端免受入口流量突增影响。
 * 规则名必须对应 GatewayConfiguration 的 route ID；计数范围为当前网关实例。
 * invocation 中基于 Redis 的应用/API 套餐限流是另一层业务控制，不能被本规则代替。
 */
@Configuration
public class SentinelGatewayRules {

    @PostConstruct
    void loadDefaultRules() {
        // setIntervalSec(1) 表示一秒统计窗口；这些是启动时加载的本地规则。
        GatewayRuleManager.loadRules(Set.of(
                new GatewayFlowRule("open-api").setCount(200).setIntervalSec(1),
                new GatewayFlowRule("management").setCount(500).setIntervalSec(1)));
    }
}
