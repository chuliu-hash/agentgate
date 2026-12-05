package com.toolgate.dto;

import lombok.Data;

/**
 * 管理域传给调用域的执行策略快照，只承载协议数据，不包含数据库访问和扣额度逻辑。
 * 获取策略与执行请求之间没有跨服务事务；这份数据描述查询时刻的 API 与套餐配置。
 */
@Data
public class InvocationPolicy {
    private Long apiId;
    private String code;
    private String method;
    /** 实际转发目标；调用服务仍需做 SSRF 检查，不能因为来自内部接口就直接信任地址。 */
    private String upstreamUrl;
    private Integer sensitivityLevel;
    /** API 配置中的超时值，单位毫秒；实际转发客户端如何应用配置需查看 RestTemplateConfig。 */
    private Integer timeoutMs;
    /** 每个应用/API 的业务 QPS 上限，与网关的路由级限流分别执行。 */
    private Integer qpsLimit;
    /** 日/月调用次数上限；实时已用数量保存在 Redis，不在此 DTO 中累加。 */
    private Integer dailyQuota;
    private Integer monthlyQuota;
}
