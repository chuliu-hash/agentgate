package com.toolgate.filter;
import jakarta.servlet.*;
import jakarta.servlet.http.*;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
/**
 * 服务间调用的入口鉴权，即使绕过 Gateway 直接访问服务端口也必须经过这里。
 * 此令牌仅代表受信服务身份，不替代用户登录、角色授权或开放 API 的 AK/SK 签名。
 * 所有服务需配置相同的高强度令牌；配置缺失、长度不足或请求头不匹配时拒绝访问。
 * 令牌比较使用 MessageDigest.isEqual；令牌传输的保密性仍依赖部署网络/TLS。
 */
@Component @Order(-100)
public class InternalServiceFilter extends OncePerRequestFilter {
 @Value("${toolgate.internal-token}") private String token;
 @Override protected void doFilterInternal(HttpServletRequest req,HttpServletResponse res,FilterChain chain) throws ServletException,IOException {
  // 只拦截内部协议路径，外部业务接口由各自的用户或签名鉴权链处理。
  if(req.getRequestURI().startsWith("/internal/")) {
   String supplied=req.getHeader("X-Toolgate-Service-Token");
   if(token == null || token.length()<32 || supplied==null || !MessageDigest.isEqual(token.getBytes(StandardCharsets.UTF_8),supplied.getBytes(StandardCharsets.UTF_8))) {
    res.sendError(403); return;
   }
  }
  chain.doFilter(req,res);
 }
}
