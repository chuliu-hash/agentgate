package com.toolgate.config;

import java.util.UUID;

import org.springframework.cloud.gateway.route.RouteLocator;
import org.springframework.cloud.gateway.route.builder.RouteLocatorBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;

/**
 * 微服务的统一 HTTP 入口：按路径选择服务，并在边界处隔离内部接口、传递追踪标识。
 * Gateway 使用 WebFlux；过滤器返回响应式处理链，不能在这里加入阻塞式数据库或 HTTP 调用。
 * 具体应用的签名、订阅和配额校验仍由 invocation 执行。
 */
@Configuration
public class GatewayConfiguration {
    @Bean
    RouteLocator routes(RouteLocatorBuilder builder) {
        // lb:// 后面是注册到 Nacos 的服务名，由 LoadBalancer 选择可用实例，无需写死 IP。
        // 精确业务前缀必须放在 /** 兜底规则之前，否则开放调用会被送到管理服务。
        // 保留原路径和请求体：签名校验依赖调用方实际签署的内容。
        return builder.routes()
            .route("open-api", r -> r.path("/openapi/**").uri("lb://toolgate-invocation"))
            .route("management", r -> r.path("/**").uri("lb://toolgate-management")).build();
    }

    @Bean
    WebFilter edgeFilter() {
        return (exchange, chain) -> {
            String path = exchange.getRequest().getURI().getPath();
            if (path.startsWith("/internal/")) {
                // 内部接口不经公网入口暴露；各服务仍需自行校验内部令牌，防止绕过网关直连。
                exchange.getResponse().setStatusCode(HttpStatus.NOT_FOUND);
                return exchange.getResponse().setComplete();
            }
            // traceId 只关联日志，不代表身份，也不能用作消息去重或额度结算凭据。
            String traceId = exchange.getRequest().getHeaders().getFirst("X-Trace-Id");
            if (traceId == null || !traceId.matches("[A-Za-z0-9-]{16,64}")) traceId = UUID.randomUUID().toString();
            String safeTraceId = traceId;
            // WebFlux 请求对象不可直接修改，使用 mutate 创建带有新请求头的 exchange。
            ServerWebExchange updated = exchange.mutate().request(r -> r.headers(h -> h.set("X-Trace-Id", safeTraceId))).build();
            updated.getResponse().getHeaders().set("X-Trace-Id", safeTraceId);
            return chain.filter(updated);
        };
    }
}
