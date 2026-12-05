package com.agentgate.service;

import com.agentgate.entity.ApiDefinition;
import com.agentgate.entity.QuotaPlan;
import com.agentgate.dto.QuotaReservation;
/**
 * 教学说明：业务服务契约，声明 Controller 或其他 Service 可调用的方法及入参与返回类型。运行时由 Spring 注入同名 Impl；逐方法的状态校验、SQL 和缓存行为见本章对应实现类。
 * 文件路径：src/main/java/com/agentgate/service/RateLimitService.java
 * 阅读建议：先看字段和入口方法，再沿调用链阅读异常分支与数据访问。
 */

public interface RateLimitService {

    /**
     * 一次 Lua 原子检查限制、消耗 QPS 令牌并预占日/月额度；任一不足都不占用资源。
     * 调用结束后必须使用返回的凭据结算，QPS 令牌不随调用结果返还。
     */
    QuotaReservation checkAndReserve(Long appId, ApiDefinition api, QuotaPlan plan);

    /**
     * 成功则确认额度，失败则释放日/月额度；同一凭据重复结算不会重复退款。
     */
    void complete(QuotaReservation reservation, boolean success);
}
