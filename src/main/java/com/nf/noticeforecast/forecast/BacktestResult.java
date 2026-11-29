package com.nf.noticeforecast.forecast;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.time.LocalDate;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** 시드 계열 백테스트 결과(CLAUDE.md 6.4, 10장). 배치 실행 시 최신 결과로 덮어쓴다. */
@Getter
@Entity
@Table(name = "backtest_result")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class BacktestResult {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long seriesId;

    @Column(nullable = false)
    private LocalDate predictedFrom;

    @Column(nullable = false)
    private LocalDate predictedTo;

    private LocalDate actual;

    @Column(nullable = false, length = 16)
    private String result;

    /** 실제 게시일 - 예측 중심(일). MISSING이면 null. */
    private Integer offsetDays;

    @Column(nullable = false)
    private Instant computedAt;

    public static BacktestResult of(Long seriesId, ForecastCalculator.BacktestEntry entry, Instant computedAt) {
        BacktestResult row = new BacktestResult();
        row.seriesId = seriesId;
        row.predictedFrom = entry.predictedFrom();
        row.predictedTo = entry.predictedTo();
        row.actual = entry.actual();
        row.result = entry.result().name();
        row.offsetDays = entry.offsetDays();
        row.computedAt = computedAt;
        return row;
    }

    public BacktestOutcome outcome() {
        return BacktestOutcome.valueOf(result);
    }
}
