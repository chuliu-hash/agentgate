package com.toolgate.config;
import com.alibaba.csp.sentinel.Entry; import com.alibaba.csp.sentinel.SphU; import com.alibaba.csp.sentinel.Tracer;
import com.alibaba.csp.sentinel.slots.block.BlockException; import com.alibaba.csp.sentinel.slots.block.RuleConstant; import com.alibaba.csp.sentinel.slots.block.degrade.DegradeRule; import com.alibaba.csp.sentinel.slots.block.degrade.DegradeRuleManager; import com.fasterxml.jackson.databind.ObjectMapper; import com.toolgate.dto.Result;
import com.toolgate.enums.ErrorCode; import com.toolgate.exception.BizException; import com.toolgate.service.ObservabilityClient;
import org.springframework.beans.factory.annotation.Value; import org.springframework.cloud.client.loadbalancer.LoadBalanced; import org.springframework.context.annotation.*;
import org.springframework.http.client.SimpleClientHttpRequestFactory; import org.springframework.web.client.RestClient; import org.springframework.web.client.support.RestClientAdapter; import org.springframework.web.service.invoker.HttpServiceProxyFactory;
import jakarta.annotation.PostConstruct; import java.util.Collections;
/**
 * 管理域调用日志域的同步 HTTP 客户端配置，避免直接访问日志数据库。
 * @LoadBalanced 将 URL 中的服务名解析为 Nacos 实例；连接/读取超时分别为 2 秒/3 秒。
 * Sentinel 在 10 秒窗口内至少收到 5 次请求且异常比例达到 50% 时熔断 10 秒。
 * 异常统计位于请求拦截器内，不涵盖所有后续响应解码/状态处理异常。
 * 服务令牌识别服务身份；查询所属应用的权限仍由管理端的登录与授权逻辑决定。
 * finally 退出 Sentinel Entry，远端错误 Result 转为本地 BizException，不伪造成功结果。
 */
@Configuration public class InternalClientConfig {
 @PostConstruct void configureInternalCircuitBreaker(){DegradeRule rule=new DegradeRule("internal-observability").setGrade(RuleConstant.DEGRADE_GRADE_EXCEPTION_RATIO).setCount(0.5).setTimeWindow(10).setMinRequestAmount(5).setStatIntervalMs(10000);DegradeRuleManager.loadRules(Collections.singletonList(rule));}
 @Bean @LoadBalanced RestClient.Builder internalRestClientBuilder(){SimpleClientHttpRequestFactory f=new SimpleClientHttpRequestFactory();f.setConnectTimeout(2000);f.setReadTimeout(3000);return RestClient.builder().requestFactory(f);}
 @Bean ObservabilityClient observabilityClient(RestClient.Builder b,ObjectMapper mapper,@Value("${toolgate.internal-token}") String token){
  RestClient client=b.baseUrl("http://toolgate-observability").defaultHeader("X-Toolgate-Service-Token",token)
   .requestInterceptor((request,body,execution)->{Entry e=null;try{e=SphU.entry("internal-observability");return execution.execute(request,body);}catch(BlockException ex){throw new BizException(ErrorCode.SYSTEM_ERROR,"日志服务暂不可用");}catch(java.io.IOException|RuntimeException ex){Tracer.trace(ex);throw ex;}finally{if(e!=null)e.exit();}})
   .defaultStatusHandler(s->s.isError(),(request,response)->{try{Result<?> r=mapper.readValue(response.getBody(),Result.class);throw new BizException(r.getCode(),r.getMessage());}catch(com.fasterxml.jackson.core.JacksonException ex){throw new BizException(ErrorCode.SYSTEM_ERROR);}}).build();
  return HttpServiceProxyFactory.builderFor(RestClientAdapter.create(client)).build().createClient(ObservabilityClient.class);
 }
}
