package com.toolgate.service;
import com.toolgate.dto.*; import org.springframework.web.bind.annotation.RequestParam; import org.springframework.web.service.annotation.GetExchange;
/**
 * invocation 访问管理域的声明式 HTTP 接口，不是本地业务实现或数据库 Mapper。
 * InternalClientConfig 创建动态代理，提供服务发现、令牌、超时和熔断。
 * 每次方法调用都会发生网络通信，调用方必须处理远端不可用的情况。
 */
public interface ManagementClient {
 /** 返回应用验签信息，含敏感凭据，不应打印或传给外部调用方。 */
 @GetExchange("/internal/v1/auth") AppAuthInfo auth(@RequestParam("appKey") String appKey);
 /** 策略只是配置快照，拿到后仍需执行 Redis 限流和额度预占。 */
 @GetExchange("/internal/v1/policy") InvocationPolicy policy(@RequestParam("appId") Long appId,@RequestParam("apiCode") String apiCode);
}
