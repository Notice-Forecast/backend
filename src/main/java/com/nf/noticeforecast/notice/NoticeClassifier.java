package com.nf.noticeforecast.notice;

import com.nf.noticeforecast.extract.card.Card;
import com.nf.noticeforecast.extract.card.CardEnums;
import com.nf.noticeforecast.extract.card.ScheduleItem;
import com.nf.noticeforecast.global.time.KoreanTime;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * 공지 종류·분류·닫히는 시각을 정한다(CLAUDE.md 16.1·16.2·16.4, 11/29 결정). DB를 모르는 순수 계산이다.
 * <ul>
 *   <li>kind: 카드의 kind. 카드가 없거나 11/29 전 카드라 kind가 없으면 제목에 모집·신청·접수·선발이 있으면 APPLY, 없으면 INFO.</li>
 *   <li>topic: 카드의 category. 없으면 제목에 "기숙사"가 있을 때만 DORM. 관심 분류라 제목을 써도 된다.</li>
 *   <li>닫히는 시각: 신청형은 신청 마감(날짜만 있으면 다음 날 00:00), 마감이 없으면 null(계속 열림).
 *   안내형은 카드 일정 중 가장 늦은 날짜, 없으면 제목에서 읽은 마감, 그것도 없으면 게시 후 7일.</li>
 * </ul>
 */
public final class NoticeClassifier {

    static final Pattern APPLY_TITLE = Pattern.compile("모집|신청|접수|선발");
    static final String DORM = "DORM";
    static final Duration INFO_OPEN = Duration.ofDays(7);

    private NoticeClassifier() {
    }

    public record Classification(String kind, String topic, Instant closesAt) {
    }

    public static Classification classify(String title, Card card, Instant postedAt, Instant deadlineAt,
                                          boolean deadlineAllDay) {
        String kind = kindOf(title, card);
        return new Classification(kind, topicOf(title, card), closesAt(kind, card, postedAt, deadlineAt, deadlineAllDay));
    }

    static String kindOf(String title, Card card) {
        if (card != null && CardEnums.in(CardEnums.KINDS, card.kind())) {
            return card.kind();
        }
        return title != null && APPLY_TITLE.matcher(title).find() ? Card.APPLY : Card.INFO;
    }

    static String topicOf(String title, Card card) {
        if (card != null && CardEnums.in(CardEnums.TOPICS, card.category())) {
            return card.category();
        }
        return title != null && title.contains("기숙사") ? DORM : null;
    }

    static Instant closesAt(String kind, Card card, Instant postedAt, Instant deadlineAt, boolean deadlineAllDay) {
        Instant deadlineEnd = deadlineAt == null ? null
                : deadlineAllDay ? deadlineAt.plus(Duration.ofDays(1)) : deadlineAt;
        Optional<Instant> latest = card == null ? Optional.empty() : card.schedule().stream()
                .filter(item -> item != null && !"PREP_START".equals(item.type()))
                .map(NoticeClassifier::endOf)
                .filter(Objects::nonNull)
                .max(Instant::compareTo);
        if (Card.APPLY.equals(kind)) {
            return deadlineEnd != null ? deadlineEnd : latest.orElse(null);
        }
        if (latest.isPresent()) {
            return latest.get();
        }
        return deadlineEnd != null ? deadlineEnd : postedAt.plus(INFO_OPEN);
    }

    /** 날짜만 있으면 그날이 끝나는 다음 날 00:00 KST, 시각이 있으면 그 시각. 읽지 못하면 null. */
    private static Instant endOf(ScheduleItem item) {
        if (item == null || item.at() == null) {
            return null;
        }
        try {
            if (Boolean.TRUE.equals(item.allDay())) {
                return LocalDate.parse(item.at()).plusDays(1).atStartOfDay(KoreanTime.ZONE).toInstant();
            }
            return OffsetDateTime.parse(item.at()).toInstant();
        } catch (RuntimeException e) {
            return null;
        }
    }
}
