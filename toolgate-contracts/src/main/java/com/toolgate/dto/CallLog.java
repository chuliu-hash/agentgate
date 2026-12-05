package com.toolgate.dto;

import lombok.Data;
import java.io.Serializable;
import java.time.LocalDateTime;

@Data
public class CallLog implements Serializable {
    private Long id;
    private String traceId;
    private Long appId;
    private Long apiId;
    private String method;
    private String path;
    private Integer statusCode;
    private Long latencyMs;
    private String clientIp;
    private Integer errorCode;
    private Integer requestSize;
    private Integer responseSize;
    private LocalDateTime createTime;
}
