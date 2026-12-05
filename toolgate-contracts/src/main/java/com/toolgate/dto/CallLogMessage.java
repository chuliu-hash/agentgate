package com.toolgate.dto;

import lombok.Data;

import java.io.Serializable;

@Data
/**
 * 教学说明：从请求 Filter 发给 MQ 的调用快照：traceId、appId/apiId、方法路径、状态耗时、IP、错误码和大小；不是请求/响应正文。
 * 文件路径：toolgate-contracts/src/main/java/com/toolgate/dto/CallLogMessage.java
 * 阅读建议：先看字段和入口方法，再沿调用链阅读异常分支与数据访问。
 */
public class CallLogMessage implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 跨服务日志关联标识，可由调用方传入，不能用它判断消息是否已经消费。 */
    private String traceId;
    /** 服务端生成的事件唯一标识；所有重试必须保留同一个值，供数据库唯一约束去重。 */
    private String eventId;
    /** 生产事件的时间（当前生产端使用上海时区）；延迟消费仍归入事件发生当天的统计。 */
    private java.time.LocalDateTime occurredAt;
    /** 消息协议版本，供消费端校验兼容性；不是 Java serialVersionUID。 */
    private int eventVersion = 1;
    /** 鉴权早期失败可能还未识别应用或 API，因此这两个 ID 允许为空。 */
    private Long appId;
    private Long apiId;
    private String method;
    private String path;
    private Integer statusCode;
    /** 调用处理耗时，毫秒；请求/响应大小字段以字节为单位，不携带正文和密钥。 */
    private Long latencyMs;
    private String clientIp;
    private Integer errorCode;
    private Integer requestSize;
    private Integer responseSize;
}
