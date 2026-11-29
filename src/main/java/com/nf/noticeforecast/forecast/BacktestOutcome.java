package com.nf.noticeforecast.forecast;

/** 백테스트 적중 판정(CLAUDE.md 10장, 11/28 결정). 예측 중심 ±7일 안이면 HIT. */
public enum BacktestOutcome {
    HIT,
    EARLY,
    LATE,
    MISSING
}
