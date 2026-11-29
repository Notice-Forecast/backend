package com.nf.noticeforecast.forecast;

import com.nf.noticeforecast.forecast.dto.BacktestResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "실측")
@RestController
@RequiredArgsConstructor
@RequestMapping(value = "/api/v1/backtest", produces = MediaType.APPLICATION_JSON_VALUE)
public class BacktestController {

    private final BacktestService backtestService;

    @Operation(summary = "예보 적중 기록(백테스트)",
            description = "시드 계열별로 마지막 회차 이전 기록만으로 예측한 결과와 적중률·평균 오차(meanErrorDays)를 돌려준다. "
                    + "실제 게시일이 예측 중심 ±7일 안이면 HIT, 밖이면 EARLY/LATE, 예측한 학기에 실제 공지가 없으면 MISSING이다.")
    @GetMapping
    public BacktestResponse latest() {
        return backtestService.latest();
    }
}
