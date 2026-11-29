package com.nf.noticeforecast.internal;

import com.nf.noticeforecast.config.OpenApiConfig;
import com.nf.noticeforecast.forecast.BacktestService;
import com.nf.noticeforecast.forecast.dto.BacktestResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "내부")
@RestController
@RequiredArgsConstructor
@RequestMapping(value = "/api/v1/internal/backtest", produces = MediaType.APPLICATION_JSON_VALUE)
public class InternalBacktestController {

    private final BacktestService backtestService;

    @Operation(summary = "백테스트 재계산",
            description = "시드 계열 전체의 백테스트를 다시 계산해 backtest_result에 저장하고 결과를 돌려준다.",
            security = @SecurityRequirement(name = OpenApiConfig.ADMIN_KEY))
    @PostMapping("/run")
    public BacktestResponse run() {
        return backtestService.run();
    }
}
