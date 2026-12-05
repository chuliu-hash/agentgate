package com.toolgate.filter;

import com.toolgate.dto.AppAuthInfo;
import com.toolgate.dto.InvocationPolicy;
import com.toolgate.dto.QuotaReservation;
import com.toolgate.enums.ErrorCode;
import com.toolgate.exception.BizException;
import com.toolgate.service.CallLogDispatchService;
import com.toolgate.service.ManagementClient;
import com.toolgate.service.RateLimitService;
import com.toolgate.utils.SignatureUtils;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.util.ReflectionTestUtils;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import java.util.Collections;
import java.util.concurrent.TimeUnit;
import org.mockito.ArgumentCaptor;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 验证真实签名过滤流程中的额度结算，而不是仅测试计数服务是否被调用。 */
@ExtendWith(MockitoExtension.class)
class SignatureFilterTest {

    @Mock private RateLimitService rateLimitService;
    @Mock private ManagementClient managementClient;
    @Mock private CallLogDispatchService callLogDispatchService;
    @Mock private StringRedisTemplate redisTemplate;
    @Mock private ValueOperations<String, String> valueOperations;

    private SignatureFilter filter;
    private final QuotaReservation reservation = new QuotaReservation("reservation", "day", "month");

    @BeforeEach
    void setUp() {
        filter = new SignatureFilter(rateLimitService, managementClient, callLogDispatchService,
                redisTemplate, new ObjectMapper());
        ReflectionTestUtils.setField(filter, "maxBodyBytes", 1048576);
        ReflectionTestUtils.setField(filter, "timestampWindowSeconds", 300L);
        ReflectionTestUtils.setField(filter, "nonceTtlMinutes", 5L);
    }

    @ParameterizedTest
    @ValueSource(ints = {200, 201, 204, 299, 302, 400, 404, 429, 500, 502, 504})
    void only2xxConfirmsQuota_otherStatusesReleaseAndPreserveResponse(int status) throws Exception {
        MockHttpServletRequest request = authorizedRequest();
        when(rateLimitService.checkAndReserve(eq(7L), any(), any())).thenReturn(reservation);
        MockHttpServletResponse response = new MockHttpServletResponse();
        byte[] body = new byte[] {1, 2, 3};

        filter.doFilter(request, response, (req, res) -> {
            res.setContentType("application/octet-stream");
            ((jakarta.servlet.http.HttpServletResponse) res).setStatus(status);
            res.getOutputStream().write(body);
        });

        verify(rateLimitService).complete(reservation, status >= 200 && status < 300);
        assertEquals(status, response.getStatus());
        assertArrayEquals(body, response.getContentAsByteArray());
        ArgumentCaptor<com.toolgate.dto.CallLogMessage> logCaptor =
                ArgumentCaptor.forClass(com.toolgate.dto.CallLogMessage.class);
        verify(callLogDispatchService).asyncSave(logCaptor.capture());
        assertNotNull(logCaptor.getValue().getEventId());
        assertNotNull(logCaptor.getValue().getOccurredAt());
        assertEquals(1, logCaptor.getValue().getEventVersion());
    }

    @Test
    void downstreamExceptionReleasesQuota() throws Exception {
        MockHttpServletRequest request = authorizedRequest();
        when(rateLimitService.checkAndReserve(eq(7L), any(), any())).thenReturn(reservation);
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, (req, res) -> {
            throw new ServletException("upstream failed");
        });

        verify(rateLimitService).complete(reservation, false);
        assertEquals(500, response.getStatus());
    }

    @Test
    void noReservationWhenQuotaRejected_doesNotCallUpstreamOrRefund() throws Exception {
        MockHttpServletRequest request = authorizedRequest();
        when(rateLimitService.checkAndReserve(eq(7L), any(), any()))
                .thenThrow(new BizException(ErrorCode.QUOTA_EXCEEDED));
        FilterChain chain = mock(FilterChain.class);

        filter.doFilter(request, new MockHttpServletResponse(), chain);

        verify(chain, never()).doFilter(any(), any());
        verify(rateLimitService, never()).complete(any(), eq(false));
        verify(rateLimitService, never()).complete(any(), eq(true));
    }

    @Test
    void settlementFailurePreservesSuccessfulResponseAndAudit() throws Exception {
        MockHttpServletRequest request = authorizedRequest();
        when(rateLimitService.checkAndReserve(eq(7L), any(), any())).thenReturn(reservation);
        doThrow(new RedisConnectionFailureException("redis down"))
                .when(rateLimitService).complete(reservation, true);
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, (req, res) -> res.getWriter().write("ok"));

        assertEquals(200, response.getStatus());
        assertEquals("ok", response.getContentAsString());
        verify(callLogDispatchService).asyncSave(any());
        verify(rateLimitService, never()).complete(reservation, false);
    }

    private MockHttpServletRequest authorizedRequest() {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/openapi/test");
        String timestamp = String.valueOf(System.currentTimeMillis() / 1000);
        request.addHeader(SignatureFilter.HEADER_APP_KEY, "app-key");
        request.addHeader(SignatureFilter.HEADER_TIMESTAMP, timestamp);
        request.addHeader(SignatureFilter.HEADER_NONCE, "nonce");
        String canonical = SignatureUtils.canonicalString("GET", "/openapi/test", Collections.emptyMap(),
                timestamp, "nonce", SignatureUtils.sha256Hex(new byte[0]));
        request.addHeader(SignatureFilter.HEADER_SIGNATURE, SignatureUtils.hmacSha256Hex("secret", canonical));

        AppAuthInfo app = new AppAuthInfo();
        app.setId(7L);
        app.setStatus("ACTIVE");
        app.setAppSecret("secret");
        when(managementClient.auth("app-key")).thenReturn(app);
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.setIfAbsent(anyString(), eq("1"), anyLong(), eq(TimeUnit.MINUTES))).thenReturn(true);
        InvocationPolicy policy = new InvocationPolicy();
        policy.setApiId(9L);
        policy.setCode("test");
        policy.setMethod("GET");
        policy.setUpstreamUrl("https://example.com");
        when(managementClient.policy(7L, "test")).thenReturn(policy);
        return request;
    }
}
