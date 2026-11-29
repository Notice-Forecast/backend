package com.nf.noticeforecast.extract;

import com.nf.noticeforecast.forecast.TermCalendar;
import com.nf.noticeforecast.forecast.TermCalendarRepository;
import com.nf.noticeforecast.global.time.KoreanTime;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * AI 추출 대상의 게시일 하한(CLAUDE.md 16.3, 11/29 결정). 이번 학기 개시일 45일 전부터 게시된 공지를 추출한다.
 * "이번 학기"는 예보의 회차 학기와 같은 45일 규칙으로 정한다(다음 학기 시작 45일 전부터는 다음 학기).
 * 학사일정이 없으면 예전처럼 최근 30일이다.
 */
@Component
@RequiredArgsConstructor
public class ExtractionWindow {

    static final int TERM_LEAD_DAYS = 45;
    static final Duration FALLBACK = Duration.ofDays(30);

    private final TermCalendarRepository termCalendarRepository;

    public Instant since(Instant now) {
        return since(termCalendarRepository.findAll(), now);
    }

    static Instant since(List<TermCalendar> terms, Instant now) {
        LocalDate today = LocalDate.ofInstant(now, KoreanTime.ZONE);
        return terms.stream()
                .map(TermCalendar::getStartDate)
                .map(start -> start.minusDays(TERM_LEAD_DAYS))
                .filter(windowStart -> !windowStart.isAfter(today))
                .max(Comparator.naturalOrder())
                .map(windowStart -> windowStart.atStartOfDay(KoreanTime.ZONE).toInstant())
                .orElse(now.minus(FALLBACK));
    }
}
