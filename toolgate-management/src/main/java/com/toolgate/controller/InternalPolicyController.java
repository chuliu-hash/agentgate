package com.toolgate.controller;
import com.toolgate.dto.*; import com.toolgate.entity.*; import com.toolgate.enums.ErrorCode; import com.toolgate.exception.BizException;
import com.toolgate.service.*; import lombok.RequiredArgsConstructor; import org.springframework.web.bind.annotation.*;
/**
 * 管理域提供给调用域的内部读取接口，由 InternalServiceFilter 校验服务令牌。
 * 管理服务拥有应用、API、订阅与套餐数据；调用服务只获取执行所需的契约快照。
 * 跨服务返回 DTO 而不是数据库实体，避免调用服务依赖管理库表结构。
 */
@RestController @RequestMapping("/internal/v1") @RequiredArgsConstructor
public class InternalPolicyController {
    private final AppService apps;
    private final ApiService apis;
    private final SubscriptionService subscriptions;
    private final QuotaPlanService plans;
 /** 返回验签所需的敏感凭据，只用于受保护的内部通信，禁止打印完整响应。 */
    @GetMapping("/auth")
    public AppAuthInfo auth(@RequestParam String appKey) {
        return apps.getAuthInfo(appKey);
    }
 /** 汇总已发布 API、有效订阅和套餐；这里不扣额度，并发预占由 invocation 在 Redis 中执行。 */
    @GetMapping("/policy")
    public InvocationPolicy policy(@RequestParam Long appId, @RequestParam String apiCode) {
        ApiDefinition api = apis.getPublishedByCode(apiCode);
        Subscription sub = subscriptions.getActive(appId, api.getId());
        if (sub == null) throw new BizException(ErrorCode.NOT_SUBSCRIBED);
        QuotaPlan plan = plans.getById(sub.getQuotaPlanId());
        if (plan == null) throw new BizException(ErrorCode.PLAN_NOT_FOUND);
        InvocationPolicy p = new InvocationPolicy();
        p.setApiId(api.getId());
        p.setCode(api.getCode());
        p.setMethod(api.getMethod());
        p.setUpstreamUrl(api.getUpstreamUrl());
        p.setSensitivityLevel(api.getSensitivityLevel());
        p.setTimeoutMs(api.getTimeoutMs());
        p.setQpsLimit(plan.getQpsLimit());
        p.setDailyQuota(plan.getDailyQuota());
        p.setMonthlyQuota(plan.getMonthlyQuota());
        return p;
    }
}
