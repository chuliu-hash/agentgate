package com.toolgate.service.impl;
import com.toolgate.dto.*; import com.toolgate.entity.ApiDefinition; import com.toolgate.mapper.ApiDefinitionMapper; import com.toolgate.service.DashboardService; import com.toolgate.service.ObservabilityClient;
import lombok.RequiredArgsConstructor; import org.springframework.stereotype.Service; import java.util.*;
/**
 * 看板的数据组合层：日志域计算调用统计，管理域补充自己拥有的 API 名称，避免跨库 JOIN。
 * 先收集去重后的 API ID，再批量查询名称，避免排行榜每一行查一次数据库（N+1 查询）。
 * JSON 数值可能被解码为不同 Number 子类型，统一 longValue 后再查主键。
 */
@Service @RequiredArgsConstructor public class DashboardServiceImpl implements DashboardService {
 private final ObservabilityClient client; private final ApiDefinitionMapper apis;
    @Override
    public DashboardSummaryDTO summary(Long appId) {
        DashboardSummaryDTO result = client.summary(appId);
        if (result.getTopApis() == null) return result;
        Set<Long> ids = new HashSet<>();
        for (Map<String, Object> row : result.getTopApis())
            if (row.get("apiId") instanceof Number)
                ids.add(((Number) row.get("apiId")).longValue());
        // 无调用记录或没有有效 API ID 时无需补名称，避免空集合生成非法 SQL：IN ()。
        if (ids.isEmpty()) return result;
        Map<Long, String> names = new HashMap<>();
        for (ApiDefinition api : apis.selectBatchIds(ids))
            names.put(api.getId(), api.getName());
        for (Map<String, Object> row : result.getTopApis())
            if (row.get("apiId") instanceof Number) {
                Long id = ((Number) row.get("apiId")).longValue();
                row.put("apiName", names.getOrDefault(id, "未知 API"));
            }
        return result;
    }
}
