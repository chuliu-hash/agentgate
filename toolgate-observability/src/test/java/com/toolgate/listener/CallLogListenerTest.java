package com.toolgate.listener;

import com.rabbitmq.client.Channel;
import com.toolgate.config.RabbitMQConfig;
import com.toolgate.dto.CallLogMessage;
import com.toolgate.service.CallLogService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.core.MessagePostProcessor;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;

import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CallLogListenerTest {

    @Mock private CallLogService callLogService;
    @Mock private RabbitTemplate rabbitTemplate;
    @Mock private Channel channel;

    private CallLogListener listener;

    @BeforeEach
    void setUp() {
        listener = new CallLogListener(callLogService, rabbitTemplate);
    }

    @Test
    void transientFailurePublishesPersistentDelayedRetryAndAcksOriginal() throws Exception {
        CallLogMessage event = event();
        doThrow(new IllegalStateException("database unavailable"))
                .when(callLogService).saveDirect(event);
        confirmPublishes(true);

        listener.onMessage(event, rawMessage(0), channel, 17L);

        ArgumentCaptor<String> exchange = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<String> routingKey = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<MessagePostProcessor> processor = ArgumentCaptor.forClass(MessagePostProcessor.class);
        ArgumentCaptor<CorrelationData> correlation = ArgumentCaptor.forClass(CorrelationData.class);
        verify(rabbitTemplate).convertAndSend(exchange.capture(), routingKey.capture(), any(),
                processor.capture(), correlation.capture());
        assertEquals(RabbitMQConfig.CALL_LOG_RETRY_EXCHANGE, exchange.getValue());
        assertEquals(RabbitMQConfig.CALL_LOG_RETRY_ROUTING_KEY, routingKey.getValue());
        Message retry = processor.getValue().postProcessMessage(new Message(new byte[0], new MessageProperties()));
        assertEquals(MessageDeliveryMode.PERSISTENT, retry.getMessageProperties().getDeliveryMode());
        assertEquals(1, retry.getMessageProperties().getHeaders().get("x-toolgate-attempt"));
        verify(channel).basicAck(17L, false);
    }

    @Test
    void exhaustedRetriesPublishToDeadLetterQueueAndAckOriginal() throws Exception {
        CallLogMessage event = event();
        doThrow(new IllegalStateException("invalid event"))
                .when(callLogService).saveDirect(event);
        confirmPublishes(true);

        listener.onMessage(event, rawMessage(3), channel, 18L);

        ArgumentCaptor<String> exchange = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<String> routingKey = ArgumentCaptor.forClass(String.class);
        verify(rabbitTemplate).convertAndSend(exchange.capture(), routingKey.capture(), any(),
                any(MessagePostProcessor.class), any(CorrelationData.class));
        assertEquals(RabbitMQConfig.CALL_LOG_DLX_EXCHANGE, exchange.getValue());
        assertEquals(RabbitMQConfig.CALL_LOG_DLQ_ROUTING_KEY, routingKey.getValue());
        verify(channel).basicAck(18L, false);
    }

    @Test
    void unconfirmedRetryKeepsOriginalMessageQueued() throws Exception {
        CallLogMessage event = event();
        doThrow(new IllegalStateException("database unavailable"))
                .when(callLogService).saveDirect(event);
        confirmPublishes(false);

        listener.onMessage(event, rawMessage(0), channel, 19L);

        verify(channel).basicNack(19L, false, true);
    }

    private void confirmPublishes(boolean ack) {
        doAnswer(invocation -> {
            CorrelationData correlation = invocation.getArgument(4);
            CompletableFuture<CorrelationData.Confirm> future = correlation.getFuture();
            future.complete(new CorrelationData.Confirm(ack, ack ? null : "broker rejected publish"));
            return null;
        }).when(rabbitTemplate).convertAndSend(anyString(), anyString(), any(),
                any(MessagePostProcessor.class), any(CorrelationData.class));
    }

    private CallLogMessage event() {
        CallLogMessage message = new CallLogMessage();
        message.setTraceId("trace-1");
        message.setEventId("event-1");
        return message;
    }

    private Message rawMessage(int attempt) {
        MessageProperties properties = new MessageProperties();
        if (attempt > 0) {
            properties.setHeader("x-toolgate-attempt", attempt);
        }
        return new Message(new byte[0], properties);
    }
}
