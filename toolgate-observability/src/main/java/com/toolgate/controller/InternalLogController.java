package com.toolgate.controller;

import com.toolgate.dto.CallLogQueryDTO;
import com.toolgate.dto.DashboardSummaryDTO;
import com.toolgate.dto.PageResult;
import com.toolgate.service.CallLogService;
import com.toolgate.service.DashboardService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.stream.Collectors;

/**
 * 日志域的内部查询入口，供管理服务调用，服务令牌由过滤器校验。
 * appId 非空时限定应用范围；null 表示管理员全局范围，管理端必须先完成用户权限校验。
 * 数据库实体留在本服务内，通过显式 DTO 转换隔离持久化模型与跨服务协议。
 */
@RestController
@RequestMapping("/internal/v1")
@RequiredArgsConstructor
public class InternalLogController {
    private final CallLogService logs;
    private final DashboardService dashboard;

    @PostMapping("/logs/query")
    public PageResult<com.toolgate.dto.CallLog> page(@RequestBody CallLogQueryDTO query,
                                                      @RequestParam(required = false) Long appId) {
        PageResult<com.toolgate.entity.CallLog> page = logs.page(query, appId);
        List<com.toolgate.dto.CallLog> rows = page.getRecords().stream().map(this::toDto).collect(Collectors.toList());
        return PageResult.of(rows, page.getTotal(), page.getCurrent(), page.getSize());
    }

    @GetMapping("/logs/{traceId}")
    public com.toolgate.dto.CallLog get(@PathVariable String traceId,
                                        @RequestParam(required = false) Long appId) {
        return toDto(logs.getByTraceId(traceId, appId));
    }

    @GetMapping("/summary")
    public DashboardSummaryDTO summary(@RequestParam(required = false) Long appId) {
        return dashboard.summary(appId);
    }

    /** 只复制契约公开的字段，后续数据库新增内部字段不会自动泄露到远程响应。 */
    private com.toolgate.dto.CallLog toDto(com.toolgate.entity.CallLog source) {
        com.toolgate.dto.CallLog result = new com.toolgate.dto.CallLog();
        result.setId(source.getId()); result.setTraceId(source.getTraceId()); result.setAppId(source.getAppId());
        result.setApiId(source.getApiId()); result.setMethod(source.getMethod()); result.setPath(source.getPath());
        result.setStatusCode(source.getStatusCode()); result.setLatencyMs(source.getLatencyMs());
        result.setClientIp(source.getClientIp()); result.setErrorCode(source.getErrorCode());
        result.setRequestSize(source.getRequestSize()); result.setResponseSize(source.getResponseSize());
        result.setCreateTime(source.getCreateTime());
        return result;
    }
}
