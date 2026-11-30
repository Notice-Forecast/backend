package com.nf.noticeforecast.global.ratelimit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.nf.noticeforecast.global.error.BusinessException;
import com.nf.noticeforecast.global.error.ErrorResponse;
import com.nf.noticeforecast.global.error.GlobalExceptionHandler;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class RateLimitInterceptorTest {

    private static void call(RateLimitInterceptor interceptor, String method, String path) {
        MockHttpServletRequest request = new MockHttpServletRequest(method, path);
        request.setServletPath(path);
        request.addHeader("X-Real-IP", "203.0.113.7");
        interceptor.preHandle(request, new MockHttpServletResponse(), new Object());
    }

    @Test
    void 기기_등록은_IP당_분당_20회까지_받는다() {
        RateLimitInterceptor interceptor = new RateLimitInterceptor();
        for (int i = 0; i < 20; i++) {
            call(interceptor, "POST", "/api/v1/devices");
        }

        assertThatThrownBy(() -> call(interceptor, "POST", "/api/v1/devices"))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void 기기당_분당_60회를_넘으면_남은_초를_담아_막는다() {
        RateLimitInterceptor interceptor = new RateLimitInterceptor();
        for (int i = 0; i < 60; i++) {
            callWithDevice(interceptor);
        }

        assertThatThrownBy(() -> callWithDevice(interceptor))
                .isInstanceOfSatisfying(RateLimitedException.class,
                        ex -> assertThat(ex.getRetryAfterSeconds()).isBetween(1L, 60L));
    }

    @Test
    void 요청_제한_오류는_Retry_After_헤더와_함께_429로_응답한다() {
        ResponseEntity<ErrorResponse> response =
                new GlobalExceptionHandler().handleRateLimited(new RateLimitedException(42));

        assertThat(response.getStatusCode().value()).isEqualTo(429);
        assertThat(response.getHeaders().getFirst(HttpHeaders.RETRY_AFTER)).isEqualTo("42");
        assertThat(response.getBody().code()).isEqualTo("RATE_LIMITED");
    }

    private static void callWithDevice(RateLimitInterceptor interceptor) {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/notices/1");
        request.setServletPath("/api/v1/notices/1");
        request.addHeader("X-Device-Id", "11111111-1111-1111-1111-111111111111");
        interceptor.preHandle(request, new MockHttpServletResponse(), new Object());
    }

    @Test
    void 복구_제한은_POST에만_건다() {
        RateLimitInterceptor interceptor = new RateLimitInterceptor();
        for (int i = 0; i < 10; i++) {
            call(interceptor, "GET", "/api/v1/devices/restore");
        }
        for (int i = 0; i < 5; i++) {
            call(interceptor, "POST", "/api/v1/devices/restore");
        }

        assertThatThrownBy(() -> call(interceptor, "POST", "/api/v1/devices/restore"))
                .isInstanceOf(BusinessException.class);
        assertThatCode(() -> call(interceptor, "POST", "/api/v1/devices")).doesNotThrowAnyException();
    }
}
