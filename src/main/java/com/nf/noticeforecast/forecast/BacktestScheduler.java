package com.nf.noticeforecast.forecast;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** 매일 04:00 KST에 백테스트를 다시 계산한다(CLAUDE.md 9.3). 로컬에서 크롤러를 끄면 함께 꺼진다. */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "app.crawl", name = "enabled", havingValue = "true")
public class BacktestScheduler {

    private final BacktestService backtestService;

    @Scheduled(cron = "0 0 4 * * *", zone = "Asia/Seoul")
    public void runDaily() {
        try {
            backtestService.run();
        } catch (RuntimeException e) {
            log.warn("daily backtest failed: {}", e.toString());
        }
    }
}
