package com.toolgate.service.impl;

import com.toolgate.dto.DashboardSummaryDTO;
import com.toolgate.entity.ApiDefinition;
import com.toolgate.mapper.ApiDefinitionMapper;
import com.toolgate.service.ObservabilityClient;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class DashboardServiceImplTest {
    @Test
    void skipsDatabaseWhenRankingHasNoValidIds() {
        ObservabilityClient client = mock(ObservabilityClient.class);
        ApiDefinitionMapper mapper = mock(ApiDefinitionMapper.class);
        DashboardServiceImpl service = new DashboardServiceImpl(client, mapper);
        DashboardSummaryDTO summary = new DashboardSummaryDTO();
        when(client.summary(null)).thenReturn(summary);
        summary.setTopApis(Collections.emptyList());
        assertSame(summary, service.summary(null));
        summary.setTopApis(List.of(new HashMap<>(Map.of("apiId", "invalid"))));
        assertSame(summary, service.summary(null));
        verifyNoInteractions(mapper);
    }

    @Test
    void enrichesRankingUsingBatchLookup() {
        ObservabilityClient client = mock(ObservabilityClient.class);
        ApiDefinitionMapper mapper = mock(ApiDefinitionMapper.class);
        DashboardServiceImpl service = new DashboardServiceImpl(client, mapper);
        DashboardSummaryDTO summary = new DashboardSummaryDTO();
        Map<String, Object> row = new HashMap<>(Map.of("apiId", 7));
        summary.setTopApis(List.of(row));
        when(client.summary(1L)).thenReturn(summary);
        ApiDefinition api = new ApiDefinition();
        api.setId(7L);
        api.setName("测试 API");
        when(mapper.selectBatchIds(Set.of(7L))).thenReturn(List.of(api));
        assertSame(summary, service.summary(1L));
        assertEquals("测试 API", row.get("apiName"));
        verify(mapper).selectBatchIds(Set.of(7L));
    }
}
