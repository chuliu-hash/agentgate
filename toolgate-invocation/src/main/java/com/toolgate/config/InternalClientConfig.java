package com.toolgate.config;

import com.alibaba.csp.sentinel.Entry;
import com.alibaba.csp.sentinel.SphU;
import com.alibaba.csp.sentinel.Tracer;
import com.alibaba.csp.sentinel.slots.block.BlockException;
import com.alibaba.csp.sentinel.slots.block.RuleConstant;
import com.alibaba.csp.sentinel.slots.block.degrade.DegradeRule;
import com.alibaba.csp.sentinel.slots.block.degrade.DegradeRuleManager;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.toolgate.dto.Result;
import com.toolgate.enums.ErrorCode;
import com.toolgate.exception.BizException;
import com.toolgate.service.ManagementClient;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.client.loadbalancer.LoadBalanced;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.support.RestClientAdapter;
import org.springframework.web.service.invoker.HttpServiceProxyFactory;
import jakarta.annotation.PostConstruct;
import java.util.Collections;

/**
 * 将 ManagementClient 接口装配成同步 HTTP 代理：服务发现、超时、服务令牌和熔断在此集中配置。
 * invocation 通过管理服务读取策略，而不是跨服务直接查询管理库。
 */
@Configuration
public class InternalClientConfig {
    @PostConstruct
    void configureInternalCircuitBreaker() {
        // 10 秒窗口内至少 5 次请求后，异常比例达到 50% 时熔断 10 秒。
        // 当前异常采集在请求拦截器内；后续响应解码/状态处理异常不一定计入该统计。
        DegradeRule rule = new DegradeRule("internal-management")
                .setGrade(RuleConstant.DEGRADE_GRADE_EXCEPTION_RATIO)
                .setCount(0.5)
                .setTimeWindow(10)
                .setMinRequestAmount(5)
                .setStatIntervalMs(10000);
        DegradeRuleManager.loadRules(Collections.singletonList(rule));
    }

    @Bean
    @LoadBalanced
    RestClient.Builder internalRestClientBuilder() {
        // @LoadBalanced 让 URL 主机名按服务名解析；两个超时均为毫秒，避免请求线程无限等待。
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(2000);
        factory.setReadTimeout(3000);
        return RestClient.builder().requestFactory(factory);
    }

    @Bean
    ManagementClient managementClient(RestClient.Builder builder, ObjectMapper mapper,
                                      @Value("${toolgate.internal-token}") String token) {
        // 服务令牌只证明服务调用身份，不能替代开放 API 的 AK/SK 验签。
        RestClient client = builder.baseUrl("http://toolgate-management")
                .defaultHeader("X-Toolgate-Service-Token", token)
                .requestInterceptor((request, body, execution) -> {
                    Entry entry = null;
                    try {
                        entry = SphU.entry("internal-management");
                        return execution.execute(request, body);
                    } catch (BlockException e) {
                        // 无法取得授权策略时拒绝调用，不能通过“默认允许”降级绕过鉴权。
                        throw new BizException(ErrorCode.SYSTEM_ERROR, "管理服务暂不可用");
                    } catch (java.io.IOException | RuntimeException e) {
                        Tracer.trace(e);
                        throw e;
                    } finally {
                        // 无论远程调用成功或抛异常，都归还 Sentinel 的资源入口。
                        if (entry != null) entry.exit();
                    }
                })
                .defaultStatusHandler(status -> status.isError(), (request, response) -> {
                    // 将远端错误响应恢复为本地业务异常，让对外错误码保持一致。
                    try {
                        Result<?> error = mapper.readValue(response.getBody(), Result.class);
                        throw new BizException(error.getCode(), error.getMessage());
                    } catch (com.fasterxml.jackson.core.JacksonException e) {
                        throw new BizException(ErrorCode.SYSTEM_ERROR);
                    }
                }).build();
        // @GetExchange 等注解描述 HTTP 协议，Spring 动态代理负责真正发起请求。
        return HttpServiceProxyFactory.builderFor(RestClientAdapter.create(client))
                .build().createClient(ManagementClient.class);
    }
}
