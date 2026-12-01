package com.nf.noticeforecast.notice;

import static org.assertj.core.api.Assertions.assertThat;

import com.nf.noticeforecast.extract.card.Card;
import com.nf.noticeforecast.extract.card.ScheduleItem;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

class NoticeClassifierTest {

    private static final Instant POSTED = Instant.parse("2026-11-23T15:00:00Z"); // 11/24 00:00 KST

    private static Card card(String kind, String category, ScheduleItem... schedule) {
        return new Card("요약", true, List.of(), List.of(schedule), List.of(), null, kind, category, null);
    }

    @Test
    void 카드의_kind와_category를_쓴다() {
        NoticeClassifier.Classification c = NoticeClassifier.classify("아무 제목", card("INFO", "ACADEMIC"), POSTED, null, false);

        assertThat(c.kind()).isEqualTo("INFO");
        assertThat(c.topic()).isEqualTo("ACADEMIC");
    }

    @Test
    void 카드가_없거나_kind가_없으면_제목_키워드로_정한다() {
        assertThat(NoticeClassifier.kindOf("2027학년도 1학기 프란치스코관 모집공고", null)).isEqualTo("APPLY");
        assertThat(NoticeClassifier.kindOf("국가장학금 1차 신청 안내", null)).isEqualTo("APPLY");
        assertThat(NoticeClassifier.kindOf("다솔관 일부 난방공급 중지 안내", null)).isEqualTo("INFO");
        Card old = new Card("요약", true, List.of(), List.of(), List.of(), null);
        assertThat(NoticeClassifier.kindOf("서류 접수 안내", old)).isEqualTo("APPLY");
    }

    @Test
    void 카드가_없으면_제목에_기숙사가_있을_때만_DORM() {
        assertThat(NoticeClassifier.topicOf("[기숙사운영센터] 프란치스코관 모집공고", null)).isEqualTo("DORM");
        assertThat(NoticeClassifier.topicOf("졸업시험 안내", null)).isNull();
    }

    @Test
    void 신청형은_마감에_닫히고_마감이_없으면_가장_늦은_일정에_닫히며_일정도_없으면_계속_열린다() {
        Instant deadline = Instant.parse("2026-11-30T09:00:00Z");
        Instant allDayDeadline = Instant.parse("2026-11-29T15:00:00Z"); // 11/30 00:00 KST

        assertThat(NoticeClassifier.closesAt("APPLY", null, POSTED, deadline, false)).isEqualTo(deadline);
        assertThat(NoticeClassifier.closesAt("APPLY", null, POSTED, allDayDeadline, true))
                .isEqualTo(Instant.parse("2026-11-30T15:00:00Z"));
        assertThat(NoticeClassifier.closesAt("APPLY", null, POSTED, null, false)).isNull();

        Card eventOnly = card("APPLY", "EVENT",
                new ScheduleItem("EVENT", "초청세미나", "2026-11-10T17:00:00+09:00", false, "NOTICE"));
        assertThat(NoticeClassifier.closesAt("APPLY", eventOnly, POSTED, null, false))
                .isEqualTo(Instant.parse("2026-11-10T08:00:00Z"));
        assertThat(NoticeClassifier.closesAt("APPLY", card("APPLY", "EVENT"), POSTED, null, false)).isNull();
    }

    @Test
    void 안내형은_가장_늦은_일정이_지나면_닫히고_일정이_없으면_게시_7일_뒤에_닫힌다() {
        Card event = card("INFO", "EVENT",
                new ScheduleItem("EVENT", "행사", "2026-11-27", true, "NOTICE"),
                new ScheduleItem("EVENT", "폐막", "2026-11-28T17:00:00+09:00", false, "NOTICE"));

        assertThat(NoticeClassifier.closesAt("INFO", event, POSTED, null, false))
                .isEqualTo(Instant.parse("2026-11-28T08:00:00Z"));
        assertThat(NoticeClassifier.closesAt("INFO", card("INFO", "GENERAL"), POSTED, null, false))
                .isEqualTo(POSTED.plusSeconds(7 * 24 * 3600));
    }
}
