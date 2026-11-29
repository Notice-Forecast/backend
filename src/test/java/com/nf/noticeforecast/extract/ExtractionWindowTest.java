package com.nf.noticeforecast.extract;

import static org.assertj.core.api.Assertions.assertThat;

import com.nf.noticeforecast.forecast.TermCalendar;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

class ExtractionWindowTest {

    private static final List<TermCalendar> TERMS = List.of(
            TermCalendar.of("2026-1", LocalDate.of(2026, 3, 3), LocalDate.of(2026, 6, 22)),
            TermCalendar.of("2026-2", LocalDate.of(2026, 8, 31), LocalDate.of(2026, 12, 20)),
            TermCalendar.of("2027-1", LocalDate.of(2027, 3, 2), null));

    @Test
    void 이번_학기_개시일_45일_전부터다() {
        // 11/29 → 2026-2(8/31)의 45일 전 7/17 00:00 KST
        assertThat(ExtractionWindow.since(TERMS, Instant.parse("2026-11-29T03:00:00Z")))
                .isEqualTo(Instant.parse("2026-07-16T15:00:00Z"));
        // 2027-1 개시 45일 전(1/16)부터는 다음 학기 기준
        assertThat(ExtractionWindow.since(TERMS, Instant.parse("2027-01-20T03:00:00Z")))
                .isEqualTo(Instant.parse("2027-01-15T15:00:00Z"));
    }

    @Test
    void 학사일정이_없으면_최근_30일이다() {
        Instant now = Instant.parse("2026-11-29T03:00:00Z");
        assertThat(ExtractionWindow.since(List.of(), now)).isEqualTo(now.minus(ExtractionWindow.FALLBACK));
    }
}
