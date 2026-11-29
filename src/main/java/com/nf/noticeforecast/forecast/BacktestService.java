package com.nf.noticeforecast.forecast;

import com.nf.noticeforecast.forecast.dto.BacktestResponse;
import com.nf.noticeforecast.global.time.KoreanTime;
import com.nf.noticeforecast.metrics.MetricsReport;
import com.nf.noticeforecast.notice.ForecastNoticeRow;
import com.nf.noticeforecast.notice.NoticeRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 시드 계열 백테스트를 계산·저장하고 조회한다(CLAUDE.md 10장, 11/28 결정).
 * 매일 04:00 KST와 POST /internal/backtest/run에서 실행한다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class BacktestService {

    private final ForecastSeriesRepository seriesRepository;
    private final NoticeRepository noticeRepository;
    private final TermCalendarRepository termCalendarRepository;
    private final BacktestResultRepository backtestResultRepository;
    private final TransactionTemplate transactionTemplate;
    private final Clock clock;

    /** 트랜잭션 밖에서 synchronized로 겹침을 막고, deleteAllInBatch + saveAll을 한 트랜잭션으로 커밋한다. */
    public synchronized BacktestResponse run() {
        Instant now = clock.instant();
        List<ForecastSeries> seeds = seriesRepository.findAllBySeedTrueOrderByIdAsc();
        Map<Long, ForecastSeries> seriesById = seeds.stream()
                .collect(Collectors.toMap(ForecastSeries::getId, Function.identity()));
        List<BacktestResult> rows = new ArrayList<>();
        if (!seeds.isEmpty()) {
            List<Long> seedIds = seeds.stream().map(ForecastSeries::getId).toList();
            Map<Long, List<ForecastNoticeRow>> noticesBySeries = noticeRepository
                    .findForecastNoticesBySeriesIds(seedIds).stream()
                    .collect(Collectors.groupingBy(ForecastNoticeRow::seriesId));
            List<TermCalendar> terms = termCalendarRepository.findAll();
            for (ForecastSeries series : seeds) {
                List<ForecastNoticeRow> notices = noticesBySeries.getOrDefault(series.getId(), List.of());
                ForecastCalculator.backtest(series.getAnchor(), notices, terms)
                        .map(entry -> BacktestResult.of(series.getId(), entry, now))
                        .ifPresent(rows::add);
            }
        }
        List<BacktestResult> saved = transactionTemplate.execute(status -> {
            backtestResultRepository.deleteAllInBatch();
            return backtestResultRepository.saveAll(rows);
        });
        BacktestResponse response = toResponse(saved == null ? List.of() : saved, seriesById);
        log.info("backtest finished: hit={}/{}, meanErrorDays={}", response.hit(), response.total(),
                response.meanErrorDays());
        return response;
    }

    @Transactional(readOnly = true)
    public BacktestResponse latest() {
        List<BacktestResult> rows = backtestResultRepository.findAllByOrderBySeriesIdAsc();
        if (rows.isEmpty()) {
            return new BacktestResponse(0, 0, null, null, List.of());
        }
        List<Long> ids = rows.stream().map(BacktestResult::getSeriesId).distinct().toList();
        Map<Long, ForecastSeries> seriesById = seriesRepository.findAllById(ids).stream()
                .collect(Collectors.toMap(ForecastSeries::getId, Function.identity()));
        return toResponse(rows, seriesById);
    }

    @Transactional(readOnly = true)
    public MetricsReport.Forecast summary() {
        List<BacktestResult> rows = backtestResultRepository.findAllByOrderBySeriesIdAsc();
        if (rows.isEmpty()) {
            return null;
        }
        int hit = (int) rows.stream().filter(r -> r.outcome() == BacktestOutcome.HIT).count();
        return MetricsReport.Forecast.of(hit, rows.size(), meanErrorDays(rows));
    }

    private static BacktestResponse toResponse(List<BacktestResult> rows, Map<Long, ForecastSeries> seriesById) {
        if (rows.isEmpty()) {
            return new BacktestResponse(0, 0, null, null, List.of());
        }
        int hit = (int) rows.stream().filter(r -> r.outcome() == BacktestOutcome.HIT).count();
        Double meanError = meanErrorDays(rows);
        Instant computedAt = rows.getFirst().getComputedAt();
        List<BacktestResponse.Item> items = rows.stream()
                .map(row -> {
                    ForecastSeries series = seriesById.get(row.getSeriesId());
                    String name = series == null ? "" : series.getName();
                    BacktestOutcome outcome = row.outcome();
                    Integer displayedOffset = (outcome == BacktestOutcome.EARLY || outcome == BacktestOutcome.LATE)
                            && row.getOffsetDays() != null ? Math.abs(row.getOffsetDays()) : null;
                    return new BacktestResponse.Item(
                            row.getSeriesId(),
                            name,
                            row.getPredictedFrom().toString(),
                            row.getPredictedTo().toString(),
                            row.getActual() == null ? null : row.getActual().toString(),
                            outcome,
                            displayedOffset);
                })
                .toList();
        return new BacktestResponse(hit, rows.size(), meanError, KoreanTime.from(computedAt), items);
    }

    /** 실제 게시일과 예측 중심의 차이 절댓값 평균(일, 소수 한 자리). 실제 회차가 없으면 null. */
    static Double meanErrorDays(List<BacktestResult> rows) {
        long count = 0;
        long sum = 0;
        for (BacktestResult row : rows) {
            if (row.getOffsetDays() != null) {
                sum += Math.abs(row.getOffsetDays());
                count++;
            }
        }
        if (count == 0) {
            return null;
        }
        return Math.round((sum * 10.0) / count) / 10.0;
    }
}
