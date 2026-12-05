package com.toolgate.config;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
/**
 * 为仍使用 Jackson 2（com.fasterxml.jackson）的代码显式提供 ObjectMapper。
 * Boot 4 的默认 JSON 栈已转向 Jackson 3，此 Bean 服务于旧版序列化调用，不能混淆两套类型。
 * JavaTimeModule 支持 LocalDateTime；关闭时间戳数组写法，保持内部事件日期的 JSON 可读性。
 * LocalDateTime 本身不携带时区，生产端和消费端必须遵守约定的业务时间语义。
 */
@Configuration
public class LegacyJsonConfig {
 @Bean public ObjectMapper legacyObjectMapper() {
  return new ObjectMapper().registerModule(new JavaTimeModule())
    .disable(com.fasterxml.jackson.databind.SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
 }
}