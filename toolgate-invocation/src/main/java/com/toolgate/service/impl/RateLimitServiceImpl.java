package com.toolgate.service.impl;

import com.toolgate.entity.ApiDefinition;
import com.toolgate.entity.QuotaPlan;
import com.toolgate.dto.QuotaReservation;
import com.toolgate.enums.ErrorCode;
import com.toolgate.exception.BizException;
import com.toolgate.service.RateLimitService;
import com.toolgate.utils.RedisConstants;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.scripting.support.ResourceScriptSource;
import org.springframework.stereotype.Service;

import jakarta.annotation.PostConstruct;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
/**
 * 教学说明：入口脚本消耗令牌并预占额度，结算脚本按调用结果确认或幂等释放额度。
 * 文件路径：toolgate-invocation/src/main/java/com/toolgate/service/impl/RateLimitServiceImpl.java
 * 阅读建议：先看字段和入口方法，再沿调用链阅读异常分支与数据访问。
 */
public class RateLimitServiceImpl implements RateLimitService {

    private static final DateTimeFormatter DAY_FORMAT = DateTimeFormatter.ofPattern("yyyyMMdd");
    private static final DateTimeFormatter MONTH_FORMAT = DateTimeFormatter.ofPattern("yyyyMM");
    private static final String CONSUME_SCRIPT_PATH = "lua/rate_limit_consume.lua";
    private static final String COMPLETE_SCRIPT_PATH = "lua/quota_complete.lua";

    private final StringRedisTemplate redisTemplate;

    /**
     * 统一提供日期、毫秒与 TTL 计算；生产使用 JVM 默认时区，测试可注入固定时钟。
     */
    private Clock clock = Clock.systemDefaultZone();

    private DefaultRedisScript<Long> consumeScript;
    private DefaultRedisScript<Long> completeScript;

    /**
     * 初始化 Redis Lua 脚本资源及结果类型；真正的原子校验在请求执行脚本时发生。
     */
    @PostConstruct
    public void init() {
        consumeScript = new DefaultRedisScript<>();
        consumeScript.setScriptSource(new ResourceScriptSource(new ClassPathResource(CONSUME_SCRIPT_PATH)));
        consumeScript.setResultType(Long.class);
        completeScript = new DefaultRedisScript<>();
        completeScript.setScriptSource(new ResourceScriptSource(new ClassPathResource(COMPLETE_SCRIPT_PATH)));
        completeScript.setResultType(Long.class);
    }

    /**
     * 单次 Lua 原子检查 QPS 与日/月额度，并预占一次调用；拒绝时不消耗其余资源。
     */
    @Override
    public QuotaReservation checkAndReserve(Long appId, ApiDefinition api, QuotaPlan plan) {
        // 没有套餐就无法确定限流和配额规则，拒绝继续扣减。
        if (plan == null) {
            throw new BizException(ErrorCode.PLAN_NOT_FOUND);
        }
        if (appId == null || api == null || api.getId() == null) {
            throw new BizException(ErrorCode.PARAM_ERROR);
        }

        Integer qpsLimit = plan.getQpsLimit();
        Integer dailyQuota = plan.getDailyQuota();
        Integer monthlyQuota = plan.getMonthlyQuota();
        // 在访问 Redis 前拦截异常配置，避免 null 变成字符串 "null" 让 Lua 无法解析。
        if (qpsLimit == null || qpsLimit <= 0
                || dailyQuota == null || dailyQuota <= 0
                || monthlyQuota == null || monthlyQuota <= 0) {
            throw new BizException(ErrorCode.PLAN_NOT_FOUND, "配额套餐配置不完整");
        }

        // 日期、毫秒和 TTL 使用同一时钟，避免跨秒或跨日时三者不一致。
        ZonedDateTime now = ZonedDateTime.now(clock);
        LocalDate today = now.toLocalDate();
        ZoneId zone = clock.getZone();

        // key 格式与旧版完全一致，滚动发布期间新旧实例可共享同一份状态。
        String rateKey = RedisConstants.RATE_LIMIT_KEY + appId + ":" + api.getId();
        String dayKey = RedisConstants.QUOTA_DAY_KEY + appId + ":" + api.getId()
                + ":" + today.format(DAY_FORMAT);
        String monthKey = RedisConstants.QUOTA_MONTH_KEY + appId + ":" + api.getId()
                + ":" + today.format(MONTH_FORMAT);
        // 使用服务端生成的独立 ID，不将可由调用方指定的 traceId 当作幂等凭据。
        String reservationKey = RedisConstants.QUOTA_RESERVATION_KEY + UUID.randomUUID();

        // 旧计数器保留到周期结束后 60 秒，再自动清理，避免历史 key 长期占用 Redis。
        long dayTtl = Duration.between(now, today.plusDays(1).atStartOfDay(zone)).getSeconds() + 60;
        long monthTtl = Duration.between(now,
                today.withDayOfMonth(1).plusMonths(1).atStartOfDay(zone)).getSeconds() + 60;

        // 一次脚本完成全部判断与写入；返回码见脚本头部注释。
        // 多个 invocation 实例共享 Redis，所以限流状态不会随请求落到不同实例而分散。
        // Lua 原子性只覆盖 Redis 内部，不包含上游 HTTP；因此预占后还需要 complete 结算。
        // 当前 key 没有 Redis Cluster hash tag，不能直接假定这些多 key 脚本兼容分片集群。
        Long result = redisTemplate.execute(
                consumeScript,
                Arrays.asList(rateKey, dayKey, monthKey, reservationKey),
                String.valueOf(qpsLimit),
                String.valueOf(qpsLimit),
                String.valueOf(clock.millis()),
                "1",
                String.valueOf(dailyQuota),
                String.valueOf(monthlyQuota),
                String.valueOf(dayTtl),
                String.valueOf(monthTtl));

        if (result == null) {
            log.error("限流与配额脚本无返回，按系统错误拒绝 appId={} apiId={}", appId, api.getId());
            throw new BizException(ErrorCode.SYSTEM_ERROR);
        }
        if (result == 1L) {
            return new QuotaReservation(reservationKey, dayKey, monthKey);
        }
        if (result == 0L) {
            throw new BizException(ErrorCode.RATE_LIMITED);
        }
        if (result == -1L) {
            log.debug("日配额用尽 appId={} apiId={}", appId, api.getId());
            throw new BizException(ErrorCode.QUOTA_EXCEEDED);
        }
        if (result == -2L) {
            log.debug("月配额用尽 appId={} apiId={}", appId, api.getId());
            throw new BizException(ErrorCode.QUOTA_EXCEEDED);
        }
        log.error("限流与配额脚本返回非法值 result={} appId={} apiId={}", result, appId, api.getId());
        throw new BizException(ErrorCode.SYSTEM_ERROR);
    }

    @Override
    public void complete(QuotaReservation reservation, boolean success) {
        Long result = redisTemplate.execute(completeScript,
                Arrays.asList(reservation.getReservationKey(), reservation.getDayKey(), reservation.getMonthKey()),
                success ? "1" : "0");
        // 0 表示已结算或凭据已过期，重复调用不再修改任何计数。
        if (result == null || (result != 0L && result != 1L)) {
            throw new BizException(ErrorCode.SYSTEM_ERROR, "额度结算失败");
        }
    }
}
