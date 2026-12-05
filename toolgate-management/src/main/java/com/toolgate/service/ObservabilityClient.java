package com.toolgate.service;
import com.toolgate.dto.*; import org.springframework.web.bind.annotation.*; import org.springframework.web.service.annotation.*;
/**
 * 通过 HTTP 查询日志域，管理服务不直接连接日志库。
 * appId 是管理端完成角色/应用归属校验后的查询范围；null 表示不限定应用的管理员查询。
 * 服务令牌不包含用户权限，调用前必须授权，不能直接信任外部自报的 appId。
 */
public interface ObservabilityClient {
 /** 多字段条件放在 POST 请求体内；该接口仅查询，不修改日志。 */
 @PostExchange("/internal/v1/logs/query") PageResult<CallLog> page(@RequestBody CallLogQueryDTO query,@RequestParam(value="appId",required=false) Long appId);
 @GetExchange("/internal/v1/logs/{traceId}") CallLog get(@PathVariable("traceId") String traceId,@RequestParam(value="appId",required=false) Long appId);
 @GetExchange("/internal/v1/summary") DashboardSummaryDTO summary(@RequestParam(value="appId",required=false) Long appId);
}
