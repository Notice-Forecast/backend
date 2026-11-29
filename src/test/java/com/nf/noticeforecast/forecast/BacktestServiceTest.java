package com.nf.noticeforecast.forecast;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.nf.noticeforecast.forecast.dto.BacktestResponse;
import com.nf.noticeforecast.global.time.KoreanTime;
import com.nf.noticeforecast.metrics.MetricsReport;
import com.nf.noticeforecast.notice.ForecastNoticeRow;
import com.nf.noticeforecast.notice.NoticeRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

class BacktestServiceTest {

    private static final Instant NOW = Instant.parse("2026-11-29T19:00:00Z"); // 11/30 04:00 KST
    private static final List<TermCalendar> TERMS = List.of(
            TermCalendar.of("2025-1", LocalDate.of(2025, 3, 4), LocalDate.of(2025, 6, 20)),
            TermCalendar.of("2025-2", LocalDate.of(2025, 9, 1), LocalDate.of(2025, 12, 19)),
            TermCalendar.of("2026-1", LocalDate.of(2026, 3, 3), LocalDate.of(2026, 6, 19)),
            TermCalendar.of("2026-2", LocalDate.of(2026, 9, 1), LocalDate.of(2026, 12, 18)));

    private static ForecastNoticeRow notice(long id, long seriesId, LocalDate postedDate) {
        Instant postedAt = postedDate.atStartOfDay(KoreanTime.ZONE).toInstant();
        return new ForecastNoticeRow(id, seriesId, 1L, "공지 " + id, postedAt, null);
    }

    private static ForecastSeries seed(long id, String name, SeriesAnchor anchor) {
        ForecastSeries series = ForecastSeries.startFrom(name, name, "학사지원팀", "ACADEMIC", NOW);
        ReflectionTestUtils.setField(series, "id", id);
        series.curate(name, anchor, true);
        return series;
    }

    @Test
    void 중심_7일_이내는_HIT_밖은_EARLY와_LATE로_판정한다() {
        // 2025-1, 2025-2, 2026-1 모두 학기 종료 20일 전 게시 → 2026-2 예측 중심 = 2026-12-18 - 20 = 2026-11-28
        List<ForecastNoticeRow> base = List.of(
                notice(1, 10, LocalDate.of(2025, 5, 31)),
                notice(2, 10, LocalDate.of(2025, 11, 29)),
                notice(3, 10, LocalDate.of(2026, 5, 30)));

        // 정확히 +7일 (2026-12-05) → HIT
        var hit = ForecastCalculator.backtest(SeriesAnchor.TERM_END,
                append(base, notice(4, 10, LocalDate.of(2026, 12, 5))), TERMS);
        assertThat(hit).isPresent();
        assertThat(hit.get().result()).isEqualTo(BacktestOutcome.HIT);
        assertThat(hit.get().offsetDays()).isEqualTo(7);

        // +8일 (2026-12-06) → LATE
        var late = ForecastCalculator.backtest(SeriesAnchor.TERM_END,
                append(base, notice(4, 10, LocalDate.of(2026, 12, 6))), TERMS);
        assertThat(late).isPresent();
        assertThat(late.get().result()).isEqualTo(BacktestOutcome.LATE);
        assertThat(late.get().offsetDays()).isEqualTo(8);

        // -9일 (2026-11-19) → EARLY
        var early = ForecastCalculator.backtest(SeriesAnchor.TERM_END,
                append(base, notice(4, 10, LocalDate.of(2026, 11, 19))), TERMS);
        assertThat(early).isPresent();
        assertThat(early.get().result()).isEqualTo(BacktestOutcome.EARLY);
        assertThat(early.get().offsetDays()).isEqualTo(-9);
    }

    @Test
    void 예측한_학기에_실제_회차가_없으면_MISSING이고_2회_미만이면_제외한다() {
        // 2025-2에 올라오고 2026-1은 건너뛰어 2026-2에 올라온 경우 → 예측 학기 2026-1에 실제 회차 없음
        List<ForecastNoticeRow> skipped = List.of(
                notice(1, 10, LocalDate.of(2025, 11, 29)),
                notice(2, 10, LocalDate.of(2026, 11, 28)));
        var missing = ForecastCalculator.backtest(SeriesAnchor.TERM_END, skipped, TERMS);
        assertThat(missing).isPresent();
        assertThat(missing.get().result()).isEqualTo(BacktestOutcome.MISSING);
        assertThat(missing.get().actual()).isNull();
        assertThat(missing.get().offsetDays()).isNull();

        // 회차 1개뿐이면 제외
        Optional<ForecastCalculator.BacktestEntry> single = ForecastCalculator.backtest(
                SeriesAnchor.TERM_END, List.of(notice(1, 10, LocalDate.of(2026, 11, 28))), TERMS);
        assertThat(single).isEmpty();
    }

    @Test
    void 백테스트_실행은_결과를_덮어쓰고_적중률과_평균_오차를_계산한다() {
        ForecastSeriesRepository seriesRepo = mock(ForecastSeriesRepository.class);
        NoticeRepository noticeRepo = mock(NoticeRepository.class);
        TermCalendarRepository termRepo = mock(TermCalendarRepository.class);
        BacktestResultRepository resultRepo = mock(BacktestResultRepository.class);
        PlatformTransactionManager txManager = mock(PlatformTransactionManager.class);
        when(txManager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        BacktestService service = new BacktestService(seriesRepo, noticeRepo, termRepo, resultRepo,
                new TransactionTemplate(txManager), Clock.fixed(NOW, ZoneOffset.UTC));

        ForecastSeries hitSeries = seed(1L, "복수전공 변경", SeriesAnchor.TERM_END);
        ForecastSeries lateSeries = seed(2L, "장학조교 모집", SeriesAnchor.TERM_START);
        ForecastSeries missingSeries = seed(3L, "전공배정", SeriesAnchor.TERM_END);
        when(seriesRepo.findAllBySeedTrueOrderByIdAsc()).thenReturn(List.of(hitSeries, lateSeries, missingSeries));
        when(termRepo.findAll()).thenReturn(TERMS);
        when(noticeRepo.findForecastNoticesBySeriesIds(List.of(1L, 2L, 3L))).thenReturn(List.of(
                // series 1: 2026-1(-20일), 2026-2(-18일 → center 대비 +2일 HIT)
                notice(11, 1, LocalDate.of(2026, 5, 30)),
                notice(12, 1, LocalDate.of(2026, 11, 30)),
                // series 2: 2026-1(시작 -10일 = 2/21), 2026-2(시작 9/1 -10 = 8/22, 실제 9/1 → +10일 LATE)
                notice(21, 2, LocalDate.of(2026, 2, 21)),
                notice(22, 2, LocalDate.of(2026, 9, 1)),
                // series 3: 2025-2 → 2026-2 (2026-1 누락 → MISSING)
                notice(31, 3, LocalDate.of(2025, 11, 29)),
                notice(32, 3, LocalDate.of(2026, 11, 28))));
        when(resultRepo.saveAll(any())).thenAnswer(inv -> inv.getArgument(0));

        BacktestResponse response = service.run();

        verify(resultRepo).deleteAllInBatch();
        assertThat(response.hit()).isEqualTo(1);
        assertThat(response.total()).isEqualTo(3);
        // HIT(+2)와 LATE(+10)의 절댓값 평균 = (2 + 10) / 2 = 6.0 (MISSING은 제외)
        assertThat(response.meanErrorDays()).isEqualTo(6.0);
        assertThat(response.items()).hasSize(3);
        // HIT는 offsetDays 생략(null), LATE는 절댓값 10, MISSING은 actual·offsetDays null
        assertThat(response.items().get(0).result()).isEqualTo(BacktestOutcome.HIT);
        assertThat(response.items().get(0).offsetDays()).isNull();
        assertThat(response.items().get(1).result()).isEqualTo(BacktestOutcome.LATE);
        assertThat(response.items().get(1).offsetDays()).isEqualTo(10);
        assertThat(response.items().get(2).result()).isEqualTo(BacktestOutcome.MISSING);
        assertThat(response.items().get(2).actual()).isNull();
        assertThat(response.items().get(2).offsetDays()).isNull();

        // summary()도 같은 hit/total/rate/meanErrorDays를 돌려준다.
        List<BacktestResult> stored = List.of(
                BacktestResult.of(1L, new ForecastCalculator.BacktestEntry(
                        LocalDate.of(2026, 11, 26), LocalDate.of(2026, 11, 30), LocalDate.of(2026, 11, 30),
                        BacktestOutcome.HIT, 2), NOW),
                BacktestResult.of(2L, new ForecastCalculator.BacktestEntry(
                        LocalDate.of(2026, 8, 20), LocalDate.of(2026, 8, 24), LocalDate.of(2026, 9, 1),
                        BacktestOutcome.LATE, 10), NOW),
                BacktestResult.of(3L, new ForecastCalculator.BacktestEntry(
                        LocalDate.of(2026, 5, 28), LocalDate.of(2026, 6, 1), null,
                        BacktestOutcome.MISSING, null), NOW));
        when(resultRepo.findAllByOrderBySeriesIdAsc()).thenReturn(stored);

        MetricsReport.Forecast summary = service.summary();
        assertThat(summary).isEqualTo(new MetricsReport.Forecast(1, 3, 0.333, 6.0));
    }

    @Test
    void 실행_전에는_빈_응답과_null_요약을_돌려준다() {
        BacktestResultRepository resultRepo = mock(BacktestResultRepository.class);
        when(resultRepo.findAllByOrderBySeriesIdAsc()).thenReturn(List.of());
        BacktestService service = new BacktestService(mock(ForecastSeriesRepository.class), mock(NoticeRepository.class),
                mock(TermCalendarRepository.class), resultRepo, mock(TransactionTemplate.class),
                Clock.fixed(NOW, ZoneOffset.UTC));

        BacktestResponse latest = service.latest();
        assertThat(latest.hit()).isZero();
        assertThat(latest.total()).isZero();
        assertThat(latest.meanErrorDays()).isNull();
        assertThat(latest.computedAt()).isNull();
        assertThat(latest.items()).isEmpty();
        assertThat(service.summary()).isNull();
    }

    private static List<ForecastNoticeRow> append(List<ForecastNoticeRow> base, ForecastNoticeRow extra) {
        var list = new java.util.ArrayList<>(base);
        list.add(extra);
        return list;
    }
}
