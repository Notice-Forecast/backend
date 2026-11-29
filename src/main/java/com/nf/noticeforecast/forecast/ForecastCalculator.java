package com.nf.noticeforecast.forecast;

import com.nf.noticeforecast.global.time.KoreanTime;
import com.nf.noticeforecast.notice.ForecastNoticeRow;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 시드 계열의 다음 게시 시기를 예측한다(CLAUDE.md 10장, 11/28 결정). DB를 모르는 순수 계산이다.
 * <ul>
 *   <li>다음 학기 시작 45일 전부터 올라온 공지는 다음 학기 회차로 본다.</li>
 *   <li>학기마다 첫 게시 한 번만 회차로 센다(재게시·추가 모집 제외).</li>
 *   <li>가중치: 최근 회차 1, 한 회차 앞설 때마다 0.8배. 2021학년도는 0.5배를 곱한다.</li>
 *   <li>예측 기간: 다음 학기 기준일 + 가중평균 m을 중심으로 ±min(7, max(2, s))일.</li>
 *   <li>신뢰도: 2회 이하 LOW, 3회 이상이고 s ≤ 7이면 HIGH, 그 외 MEDIUM.</li>
 * </ul>
 */
public final class ForecastCalculator {

    static final int NEXT_TERM_LEAD_DAYS = 45;
    static final int MIN_ROUNDS_FOR_ANNUAL = 3;
    static final double RECENCY_DECAY = 0.8;
    static final double COVID_YEAR_WEIGHT = 0.5;
    static final long MIN_HALF_WIDTH = 2;
    static final long MAX_HALF_WIDTH = 7;

    private ForecastCalculator() {
    }

    public record Round(String term, LocalDate postedAt, Long noticeId, long offsetDays) {
    }

    public record Prediction(LocalDate expectedFrom, LocalDate expectedTo, LocalDate semesterEnd,
                             ForecastConfidence confidence, String reason, List<Round> past,
                             double meanOffsetDays, double stdDevDays) {
    }

    /**
     * 시드 계열 하나의 백테스트 결과(CLAUDE.md 10장).
     *
     * @param offsetDays 실제 게시일 - 예측 중심(일). EARLY는 음수, LATE는 양수, MISSING은 null
     */
    public record BacktestEntry(LocalDate predictedFrom, LocalDate predictedTo, LocalDate actual,
                                BacktestOutcome result, Integer offsetDays) {
    }

    private record Stats(double mean, double stdDev, long roundedMean, long halfWidth) {
    }

    public static Prediction predict(SeriesAnchor anchor, List<ForecastNoticeRow> notices,
                                     List<TermCalendar> terms, LocalDate today) {
        if (anchor == null || terms.isEmpty()) {
            return empty();
        }
        List<TermCalendar> sortedTerms = terms.stream()
                .sorted(Comparator.comparing(TermCalendar::getStartDate))
                .toList();
        List<Round> rounds = firstRoundPerTerm(anchor, notices, sortedTerms);
        if (rounds.isEmpty()) {
            return empty();
        }

        Stats stats = stats(rounds);
        String annualSemester = fixedSemester(rounds);
        Set<String> postedTerms = rounds.stream().map(Round::term).collect(Collectors.toSet());
        List<TermCalendar> candidates = withEstimatedNextTerms(sortedTerms);
        LocalDate expectedFrom = null;
        LocalDate expectedTo = null;
        LocalDate semesterEnd = null;
        for (TermCalendar term : candidates) {
            if (postedTerms.contains(term.getTerm())) {
                continue;
            }
            if (annualSemester != null && !term.getTerm().endsWith(annualSemester)) {
                continue;
            }
            LocalDate anchorDate = anchorDate(term, anchor);
            if (anchorDate == null) {
                continue;
            }
            LocalDate center = anchorDate.plusDays(stats.roundedMean());
            LocalDate from = center.minusDays(stats.halfWidth());
            LocalDate to = center.plusDays(stats.halfWidth());
            if (!to.isBefore(today)) {
                expectedFrom = from;
                expectedTo = to;
                semesterEnd = term.getEndDate();
                break;
            }
        }

        int count = rounds.size();
        ForecastConfidence confidence = count <= 2 ? ForecastConfidence.LOW
                : (stats.stdDev() <= MAX_HALF_WIDTH ? ForecastConfidence.HIGH : ForecastConfidence.MEDIUM);
        List<Round> latestFirst = new ArrayList<>(rounds);
        latestFirst.sort(Comparator.comparing(Round::postedAt).reversed().thenComparing(Round::noticeId, Comparator.reverseOrder()));
        return new Prediction(expectedFrom, expectedTo, semesterEnd, confidence, reasonText(anchor, count, stats.roundedMean()),
                latestFirst, stats.mean(), stats.stdDev());
    }

    /**
     * 마지막 회차를 정답으로 두고 그 이전 회차만으로 다음 학기를 예측해 판정한다(CLAUDE.md 10장, 11/28 결정).
     * 회차가 2회 미만이거나 기준점이 없으면 제외한다. 예측한 학기에 실제 회차가 없으면 MISSING.
     * 실제 게시일이 예측 중심 ±7일 안이면 HIT, 밖이면 EARLY/LATE.
     */
    public static Optional<BacktestEntry> backtest(SeriesAnchor anchor, List<ForecastNoticeRow> notices,
                                                   List<TermCalendar> terms) {
        if (anchor == null || terms.isEmpty()) {
            return Optional.empty();
        }
        List<TermCalendar> sortedTerms = terms.stream()
                .sorted(Comparator.comparing(TermCalendar::getStartDate))
                .toList();
        List<Round> rounds = firstRoundPerTerm(anchor, notices, sortedTerms);
        if (rounds.size() < 2) {
            return Optional.empty();
        }
        Round lastRound = rounds.getLast();
        List<Round> priorRounds = rounds.subList(0, rounds.size() - 1);
        Stats stats = stats(priorRounds);
        String annualSemester = fixedSemester(priorRounds);

        String lastPriorTermCode = priorRounds.getLast().term();
        LocalDate lastPriorStart = sortedTerms.stream()
                .filter(t -> t.getTerm().equals(lastPriorTermCode))
                .map(TermCalendar::getStartDate)
                .findFirst()
                .orElse(null);
        if (lastPriorStart == null) {
            return Optional.empty();
        }
        List<TermCalendar> candidates = withEstimatedNextTerms(sortedTerms);
        TermCalendar predictedTerm = candidates.stream()
                .filter(t -> t.getStartDate().isAfter(lastPriorStart)
                        && anchorDate(t, anchor) != null
                        && (annualSemester == null || t.getTerm().endsWith(annualSemester)))
                .findFirst()
                .orElse(null);
        if (predictedTerm == null) {
            return Optional.empty();
        }

        LocalDate center = anchorDate(predictedTerm, anchor).plusDays(stats.roundedMean());
        LocalDate from = center.minusDays(stats.halfWidth());
        LocalDate to = center.plusDays(stats.halfWidth());
        if (!lastRound.term().equals(predictedTerm.getTerm())) {
            return Optional.of(new BacktestEntry(from, to, null, BacktestOutcome.MISSING, null));
        }
        LocalDate actual = lastRound.postedAt();
        long diff = ChronoUnit.DAYS.between(center, actual);
        BacktestOutcome outcome = Math.abs(diff) <= MAX_HALF_WIDTH ? BacktestOutcome.HIT
                : (diff < 0 ? BacktestOutcome.EARLY : BacktestOutcome.LATE);
        return Optional.of(new BacktestEntry(from, to, actual, outcome, (int) diff));
    }

    private static Stats stats(List<Round> rounds) {
        int count = rounds.size();
        double sumW = 0;
        double sumWX = 0;
        double[] weights = new double[count];
        for (int i = 0; i < count; i++) {
            Round round = rounds.get(i);
            int ageFromLatest = (count - 1) - i;
            double w = Math.pow(RECENCY_DECAY, ageFromLatest);
            if (round.term().startsWith("2021-")) {
                w *= COVID_YEAR_WEIGHT;
            }
            weights[i] = w;
            sumW += w;
            sumWX += w * round.offsetDays();
        }
        double mean = sumWX / sumW;
        double variance = 0;
        for (int i = 0; i < count; i++) {
            double diff = rounds.get(i).offsetDays() - mean;
            variance += weights[i] * diff * diff;
        }
        double stdDev = Math.sqrt(variance / sumW);
        long halfWidth = Math.min(MAX_HALF_WIDTH, Math.max(MIN_HALF_WIDTH, Math.round(stdDev)));
        return new Stats(mean, stdDev, Math.round(mean), halfWidth);
    }

    /** 과거 회차가 3회 이상이고 모두 같은 학기(-1 또는 -2)에만 올라왔으면 그 접미사("-1"·"-2"), 아니면 null(11/29 결정). */
    static String fixedSemester(List<Round> rounds) {
        if (rounds.size() < MIN_ROUNDS_FOR_ANNUAL) {
            return null;
        }
        String semester = semesterSuffix(rounds.getFirst().term());
        if (semester == null) {
            return null;
        }
        for (Round round : rounds) {
            if (!semester.equals(semesterSuffix(round.term()))) {
                return null;
            }
        }
        return semester;
    }

    private static String semesterSuffix(String term) {
        if (term == null) {
            return null;
        }
        int dash = term.indexOf('-');
        return dash >= 0 && dash + 1 < term.length() ? term.substring(dash) : null;
    }

    static List<Round> firstRoundPerTerm(SeriesAnchor anchor, List<ForecastNoticeRow> notices,
                                         List<TermCalendar> sortedTerms) {
        List<ForecastNoticeRow> ordered = notices.stream()
                .sorted(Comparator.comparing(ForecastNoticeRow::postedAt).thenComparing(ForecastNoticeRow::id))
                .toList();
        Map<String, Round> byTerm = new LinkedHashMap<>();
        for (ForecastNoticeRow notice : ordered) {
            LocalDate posted = LocalDate.ofInstant(notice.postedAt(), KoreanTime.ZONE);
            TermCalendar term = assignTerm(posted, sortedTerms);
            if (term == null || byTerm.containsKey(term.getTerm())) {
                continue;
            }
            LocalDate anchorDate = anchorDate(term, anchor);
            if (anchorDate == null) {
                continue;
            }
            long offset = ChronoUnit.DAYS.between(anchorDate, posted);
            byTerm.put(term.getTerm(), new Round(term.getTerm(), posted, notice.id(), offset));
        }
        return new ArrayList<>(byTerm.values());
    }

    /** 다음 학기 시작 45일 전부터는 다음 학기로 본다. 학사일정이 없는 해(2019·2020)는 null. */
    static TermCalendar assignTerm(LocalDate posted, List<TermCalendar> sortedTerms) {
        TermCalendar matched = null;
        for (TermCalendar term : sortedTerms) {
            if (!posted.isBefore(term.getStartDate().minusDays(NEXT_TERM_LEAD_DAYS))) {
                matched = term;
            }
        }
        return matched;
    }

    /**
     * 게시일이 속한 학기 코드(예: "2026-2"). {@code sortedTerms}는 startDate 오름차순(추정 학기 포함 가능).
     * 학사일정이 없는 해(2019·2020 등)는 연도·월로 1/2학기를 나눈다.
     */
    public static String termOfSorted(LocalDate posted, List<TermCalendar> sortedTerms) {
        TermCalendar matched = assignTerm(posted, sortedTerms);
        if (matched != null) {
            return matched.getTerm();
        }
        return posted.getYear() + "-" + (posted.getMonthValue() <= 7 ? 1 : 2);
    }

    static LocalDate anchorDate(TermCalendar term, SeriesAnchor anchor) {
        return anchor == SeriesAnchor.TERM_START ? term.getStartDate() : term.getEndDate();
    }

    /**
     * DB에 다음 학기 학사일정이 아직 없으면 작년 같은 학기 날짜에 1년을 더해 추정한다(11/29 결정).
     * 가장 최근 학기가 시작일만 있고 끝(방학 시작 전날)이 아직 없을 때도 끝을 같은 방식으로 채운다.
     * 그러지 않으면 학기 끝 기준 계열이 그 학기를 건너뛰어 1년 뒤로 예측된다. DB 엔티티는 바꾸지 않고 복사본을 쓴다.
     */
    public static List<TermCalendar> withEstimatedNextTerms(List<TermCalendar> sortedTerms) {
        if (sortedTerms.isEmpty()) {
            return List.of();
        }
        Map<String, TermCalendar> byCode = sortedTerms.stream()
                .collect(Collectors.toMap(TermCalendar::getTerm, Function.identity(), (a, b) -> b));
        List<TermCalendar> extended = new ArrayList<>(sortedTerms);
        String latest = sortedTerms.getLast().getTerm();
        String[] parts = latest.split("-");
        if (parts.length != 2) {
            return extended;
        }
        int year;
        int semester;
        try {
            year = Integer.parseInt(parts[0]);
            semester = Integer.parseInt(parts[1]);
        } catch (NumberFormatException e) {
            return extended;
        }
        TermCalendar latestTerm = sortedTerms.getLast();
        TermCalendar latestPrevYear = byCode.get((year - 1) + "-" + semester);
        if (latestTerm.getEndDate() == null && latestPrevYear != null && latestPrevYear.getEndDate() != null) {
            TermCalendar filled = TermCalendar.of(latest, latestTerm.getStartDate(),
                    latestPrevYear.getEndDate().plusYears(1));
            extended.set(extended.size() - 1, filled);
            byCode.put(latest, filled);
        }
        for (int i = 0; i < 2; i++) {
            if (semester == 1) {
                semester = 2;
            } else {
                year++;
                semester = 1;
            }
            String code = year + "-" + semester;
            if (byCode.containsKey(code)) {
                continue;
            }
            TermCalendar prevYear = byCode.get((year - 1) + "-" + semester);
            if (prevYear != null) {
                LocalDate estStart = prevYear.getStartDate().plusYears(1);
                LocalDate estEnd = prevYear.getEndDate() == null ? null : prevYear.getEndDate().plusYears(1);
                TermCalendar estimated = TermCalendar.of(code, estStart, estEnd);
                extended.add(estimated);
                byCode.put(code, estimated);
            }
        }
        return extended;
    }

    static String reasonText(SeriesAnchor anchor, int count, long meanDays) {
        String anchorLabel = anchor == SeriesAnchor.TERM_START ? "학기 시작" : "학기 종료";
        String offsetLabel;
        if (meanDays == 0) {
            offsetLabel = "당일";
        } else if (Math.abs(meanDays) >= 14) {
            long weeks = Math.round(Math.abs(meanDays) / 7.0);
            offsetLabel = weeks + "주 " + (meanDays < 0 ? "전" : "후");
        } else {
            offsetLabel = Math.abs(meanDays) + "일 " + (meanDays < 0 ? "전" : "후");
        }
        if (count == 1) {
            return "지난 회차는 " + anchorLabel + " " + offsetLabel + "에 올라왔어요.";
        }
        return "최근 " + count + "개 학기 평균 " + anchorLabel + " " + offsetLabel + "에 올라왔어요.";
    }

    private static Prediction empty() {
        return new Prediction(null, null, null, ForecastConfidence.LOW, "예측할 과거 회차가 부족해요.", List.of(), 0, 0);
    }
}
