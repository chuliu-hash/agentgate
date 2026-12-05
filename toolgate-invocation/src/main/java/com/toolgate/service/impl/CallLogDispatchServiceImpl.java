package com.toolgate.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.toolgate.config.RabbitMQConfig;
import com.toolgate.dto.CallLogMessage;
import com.toolgate.service.CallLogDispatchService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.util.Comparator;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

/**
 * 调用域的日志发送端：请求线程先写本地 outbox 文件，定时任务再发送到 RabbitMQ。
 * MQ 暂不可用时保留文件重试，使请求处理与日志库写入解耦；outbox 目录需要持久化挂载。
 * 这是文件待发送队列，不是与业务数据库共用事务的 transactional outbox。
 * 发送成功后进程可能在删文件前退出，所以消费端必须按 eventId 幂等处理。
 */
@Slf4j
@Service
public class CallLogDispatchServiceImpl implements CallLogDispatchService {
    private final RabbitTemplate rabbitTemplate;
    private final ObjectMapper mapper;
    private final Path outbox;

    public CallLogDispatchServiceImpl(RabbitTemplate rabbitTemplate, ObjectMapper mapper,
                                      @Value("${toolgate.outbox.directory:./data/call-log-outbox}") String directory) {
        this.rabbitTemplate = rabbitTemplate;
        this.mapper = mapper;
        this.outbox = Paths.get(directory).toAbsolutePath().normalize();
    }

    @Override
    public void asyncSave(CallLogMessage message) {
        // 名称虽含 async，此方法没有 @Async：本地文件写入在当前线程完成，只有 MQ 发送异步轮询。
        try {
            Files.createDirectories(outbox);
            Path pending = outbox.resolve(String.format("%013d-%s.json", System.currentTimeMillis(), UUID.randomUUID()));
            byte[] bytes = mapper.writeValueAsBytes(message);
            try (FileChannel channel = FileChannel.open(pending, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)) {
                ByteBuffer buffer = ByteBuffer.wrap(bytes);
                while (buffer.hasRemaining()) channel.write(buffer);
                // 请求将文件内容刷新到存储设备；不代表后续 MQ 发送或数据库消费已经成功。
                channel.force(true);
            }
        } catch (Exception e) {
            // 当前实现记录错误而不向外抛异常：磁盘故障时不能保证事件落盘，需要关注此错误日志。
            log.error("调用日志无法写入本地待发送队列 traceId={}", message.getTraceId(), e);
        }
    }

    @Scheduled(fixedDelayString = "${toolgate.outbox.poll-ms:3000}")
    public synchronized void publishPending() {
        // synchronized 只限制当前实例的并发扫描；每个实例应拥有独立的 outbox 目录。
        // 每轮最多处理 100 个文件，失败文件保留；文件名排序并不提供跨实例的全局事件顺序。
        if (!Files.isDirectory(outbox)) return;
        try (Stream<Path> files = Files.list(outbox)) {
            files.filter(path -> path.getFileName().toString().endsWith(".json"))
                    .sorted(Comparator.comparing(path -> path.getFileName().toString()))
                    .limit(100).forEach(this::publishOne);
        } catch (Exception e) {
            log.error("扫描调用日志待发送队列失败 directory={}", outbox, e);
        }
    }

    private void publishOne(Path path) {
        try {
            CallLogMessage message = mapper.readValue(Files.readAllBytes(path), CallLogMessage.class);
            CorrelationData correlation = new CorrelationData(message.getEventId());
            rabbitTemplate.convertAndSend(RabbitMQConfig.CALL_LOG_EXCHANGE,
                    RabbitMQConfig.CALL_LOG_ROUTING_KEY, message, outgoing -> {
                        outgoing.getMessageProperties().setDeliveryMode(MessageDeliveryMode.PERSISTENT);
                        return outgoing;
                    }, correlation);
            // Publisher Confirm 表示 broker 确认接收；Returned 非空表示消息未成功路由到队列。
            // 两者都正常才删除文件；这仍不表示 observability 已完成数据库事务。
            CorrelationData.Confirm confirm = correlation.getFuture().get(5, TimeUnit.SECONDS);
            if (!confirm.isAck() || correlation.getReturned() != null) {
                throw new IllegalStateException("RabbitMQ rejected or unroutable call-log event: " + confirm.getReason());
            }
            Files.deleteIfExists(path);
        } catch (Exception e) {
            log.warn("调用日志待发送事件保留待重试 file={}", path.getFileName(), e);
        }
    }
}
