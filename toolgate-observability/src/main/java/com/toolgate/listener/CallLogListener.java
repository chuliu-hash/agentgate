package com.toolgate.listener;

import com.rabbitmq.client.Channel;
import com.toolgate.config.RabbitMQConfig;
import com.toolgate.dto.CallLogMessage;
import com.toolgate.service.CallLogService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.amqp.support.AmqpHeaders;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.util.concurrent.TimeUnit;

/**
 * 日志消费端：事务落库成功后才手动 ACK；失败时转入延迟重试，次数耗尽后转入死信队列。
 * ACK 丢失会引起重复投递，因此必须依赖 saveDirect 的 eventId 去重，不能假定消息只到达一次。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class CallLogListener {

    private static final String ATTEMPT_HEADER = "x-toolgate-attempt";
    private static final int MAX_RETRIES = 3;
    private static final long CONFIRM_TIMEOUT_SECONDS = 5;

    private final CallLogService callLogService;
    private final RabbitTemplate rabbitTemplate;

    @RabbitListener(queues = RabbitMQConfig.CALL_LOG_QUEUE)
    public void onMessage(CallLogMessage message, Message rawMessage, Channel channel,
                          @Header(AmqpHeaders.DELIVERY_TAG) long deliveryTag) throws IOException {
        try {
            // 通过另一个 Spring Bean 调用，事务代理提交日志与统计后才会返回。
            callLogService.saveDirect(message);
            channel.basicAck(deliveryTag, false);
        } catch (Exception failure) {
            int attempt = readAttempt(rawMessage);
            try {
                if (attempt < MAX_RETRIES) {
                    // 先确认新消息已经发布，再 ACK 原消息，避免“原消息已删、新消息未发”的丢失窗口。
                    // 延迟由 RabbitMQConfig 的重试队列 TTL 实现，不在消费线程中 sleep。
                    publishAndConfirm(message, RabbitMQConfig.CALL_LOG_RETRY_EXCHANGE,
                            RabbitMQConfig.CALL_LOG_RETRY_ROUTING_KEY, attempt + 1);
                    channel.basicAck(deliveryTag, false);
                    log.warn("调用日志消费失败，已安排延迟重试 traceId={} eventId={} attempt={}",
                            message.getTraceId(), message.getEventId(), attempt + 1, failure);
                } else {
                    publishAndConfirm(message, RabbitMQConfig.CALL_LOG_DLX_EXCHANGE,
                            RabbitMQConfig.CALL_LOG_DLQ_ROUTING_KEY, attempt);
                    channel.basicAck(deliveryTag, false);
                    log.error("调用日志重试耗尽，已送入死信队列 traceId={} eventId={}",
                            message.getTraceId(), message.getEventId(), failure);
                }
            } catch (Exception publishFailure) {
                log.error("调用日志转移失败，原消息重新入队 traceId={} eventId={} attempt={}",
                        message.getTraceId(), message.getEventId(), attempt, publishFailure);
                // 转移失败就保留原消息重新入队；false 只处理本条，true 表示重新入队。
                channel.basicNack(deliveryTag, false, true);
            }
        }
    }

    private void publishAndConfirm(CallLogMessage message, String exchange, String routingKey,
                                   int attempt) throws Exception {
        // CorrelationData 关联本次发布确认；正文中的 eventId 保持不变，维持消费幂等。
        CorrelationData correlation = new CorrelationData(message.getEventId() + ":" + attempt);
        rabbitTemplate.convertAndSend(exchange, routingKey, message, outgoing -> {
            outgoing.getMessageProperties().setDeliveryMode(MessageDeliveryMode.PERSISTENT);
            outgoing.getMessageProperties().setHeader(ATTEMPT_HEADER, attempt);
            return outgoing;
        }, correlation);

        CorrelationData.Confirm confirm = correlation.getFuture()
                .get(CONFIRM_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        if (!confirm.isAck() || correlation.getReturned() != null) {
            throw new IllegalStateException("RabbitMQ did not confirm the retry/DLQ publish: " + confirm.getReason());
        }
    }

    private int readAttempt(Message message) {
        Object value = message.getMessageProperties().getHeaders().get(ATTEMPT_HEADER);
        if (value instanceof Number) {
            return Math.max(0, ((Number) value).intValue());
        }
        return 0;
    }
}
