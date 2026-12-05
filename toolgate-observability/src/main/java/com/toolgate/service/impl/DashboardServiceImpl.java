package com.toolgate.service.impl;
import com.toolgate.dto.DashboardSummaryDTO; import com.toolgate.mapper.CallLogMapper; import com.toolgate.service.DashboardService;
import lombok.RequiredArgsConstructor; import org.springframework.stereotype.Service; import java.time.LocalDate; import java.time.LocalDateTime; import java.util.ArrayList;
@Service @RequiredArgsConstructor
public class DashboardServiceImpl implements DashboardService {
 private final CallLogMapper logs;
 @Override public DashboardSummaryDTO summary(Long appId) {
  LocalDateTime start=LocalDate.now().atStartOfDay(); long calls=logs.countSince(start,appId); long success=logs.countSuccessSince(start,appId); Double avg=logs.averageLatencySince(start,appId);
  DashboardSummaryDTO result=new DashboardSummaryDTO(); result.setTodayCalls(calls);result.setSuccessCalls(success);result.setSuccessRate(calls==0?0D:Math.round(success*10000D/calls)/100D);
  result.setAvgLatencyMs(avg==null?0D:Math.round(avg*100D)/100D);result.setActiveApps(logs.countDistinctAppsSince(start,appId));result.setTopApis(new ArrayList<>(logs.topApisSince(start,appId)));return result;
 }
}
