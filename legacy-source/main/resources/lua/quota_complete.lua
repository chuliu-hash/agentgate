-- KEYS[1] = 唯一预占凭据；KEYS[2]/KEYS[3] = 预占时的日/月 key。
-- ARGV[1] = 1 确认成功，0 释放失败请求。QPS 令牌始终不返还。
-- 返回 1 已结算，0 已结算过或凭据过期，-1 参数/计数非法。
if ARGV[1] ~= '0' and ARGV[1] ~= '1' then
    return -1
end
if redis.call('EXISTS', KEYS[1]) == 0 then
    return 0
end

if ARGV[1] == '0' then
    -- 先读完再写，损坏数据拒绝结算；过期的旧周期 key 不重建、不产生负数。
    local day = tonumber(redis.call('GET', KEYS[2]) or '0')
    local month = tonumber(redis.call('GET', KEYS[3]) or '0')
    if day == nil or month == nil or day < 0 or month < 0 then
        return -1
    end
    if day > 0 then
        redis.call('DECR', KEYS[2])
    end
    if month > 0 then
        redis.call('DECR', KEYS[3])
    end
end

-- 与退还在同一次脚本内删除凭据，防止重复结算或成功后又退款。
redis.call('DEL', KEYS[1])
return 1
