package com.nf.noticeforecast.global.ratelimit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import com.nf.noticeforecast.global.error.GlobalExceptionHandler;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

class RateLimitRetryAfterMvcTest {

    private static final String DEVICE_ID = "22222222-2222-2222-2222-222222222222";

    @RestController
    static class PingController {
        @GetMapping("/api/v1/ping")
        String ping() {
            return "ok";
        }
    }

    @Test
    void 인터셉터에서_막힌_요청은_429와_Retry_After_헤더로_응답한다() throws Exception {
        MockMvc mvc = MockMvcBuilders.standaloneSetup(new PingController())
                .addInterceptors(new RateLimitInterceptor())
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();

        for (int i = 0; i < 60; i++) {
            mvc.perform(get("/api/v1/ping").header("X-Device-Id", DEVICE_ID));
        }
        MockHttpServletResponse response = mvc.perform(get("/api/v1/ping").header("X-Device-Id", DEVICE_ID))
                .andReturn().getResponse();

        assertThat(response.getStatus()).isEqualTo(429);
        assertThat(Long.parseLong(response.getHeader(HttpHeaders.RETRY_AFTER))).isBetween(1L, 60L);
        assertThat(response.getContentAsString()).contains("RATE_LIMITED");
    }
}
