package com.toolgate.service.impl;
import com.toolgate.dto.*; import com.toolgate.service.CallLogService; import com.toolgate.service.ObservabilityClient;
import lombok.RequiredArgsConstructor; import org.springframework.stereotype.Service;
/**
 * 管理端日志查询门面：底层通过 HTTP 委托日志服务，管理库不存调用明细。
 * 保留 saveDirect 的显式拒绝，防止迁移遗留调用误向管理域写入日志。
 * page/getByTraceId 的 appId 范围必须由上层根据当前用户权限确定。
 */
@Service @RequiredArgsConstructor public class CallLogServiceImpl implements CallLogService {
 private final ObservabilityClient client;
    @Override
    public void saveDirect(CallLogMessage message) {
        throw new UnsupportedOperationException("调用日志由 observability 服务持久化");
    }

    @Override
    public PageResult<CallLog> page(CallLogQueryDTO query, Long appId) {
        return client.page(query, appId);
    }

    @Override
    public CallLog getByTraceId(String traceId, Long appId) {
        return client.get(traceId, appId);
    }
}
