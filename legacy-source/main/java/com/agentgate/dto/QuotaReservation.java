package com.agentgate.dto;

import lombok.Value;

/**
 * 一次请求的额度预占凭据。保存原始周期 key，跨日/月结束调用时也只结算原周期。
 * 仅在服务内部传递，不接受客户端提供的 key 或预占标识。
 */
@Value
public class QuotaReservation {

    String reservationKey;
    String dayKey;
    String monthKey;
}
