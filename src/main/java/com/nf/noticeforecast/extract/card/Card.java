package com.nf.noticeforecast.extract.card;

import java.util.List;

/**
 * AI가 만든 공지 카드(CLAUDE.md 6.1). kind·category·contact는 11/29에 더했다. 그 전에 만든 카드는 이 값이 null이다.
 *
 * @param kind     APPLY(신청형) 또는 INFO(안내형). CLAUDE.md 16.1
 * @param category AI가 고른 분류(목록의 topic). ACADEMIC, SCHOLARSHIP, CAREER, EVENT, DORM, GENERAL
 * @param contact  문의처(담당 부서·내선번호). 없으면 null
 */
public record Card(
        String summary,
        Boolean forStudents,
        List<CardCondition> conditions,
        List<ScheduleItem> schedule,
        List<CardDocument> documents,
        String howToApply,
        String kind,
        String category,
        String contact) {

    public static final String APPLY = "APPLY";
    public static final String INFO = "INFO";

    public Card {
        conditions = conditions == null ? List.of() : List.copyOf(conditions);
        schedule = schedule == null ? List.of() : List.copyOf(schedule);
        documents = documents == null ? List.of() : List.copyOf(documents);
    }

    /** kind·category·contact 없이 만든다. 11/29 전 카드 형식과 테스트용. */
    public Card(String summary, Boolean forStudents, List<CardCondition> conditions, List<ScheduleItem> schedule,
                List<CardDocument> documents, String howToApply) {
        this(summary, forStudents, conditions, schedule, documents, howToApply, null, null, null);
    }

    /** is 접두어를 쓰면 JSON에 info 필드가 생겨서 이 이름을 쓴다. */
    public boolean infoKind() {
        return INFO.equals(kind);
    }

    public Card withConditions(List<CardCondition> newConditions) {
        return new Card(summary, forStudents, newConditions, schedule, documents, howToApply, kind, category, contact);
    }

    public Card withSchedule(List<ScheduleItem> newSchedule) {
        return new Card(summary, forStudents, conditions, newSchedule, documents, howToApply, kind, category, contact);
    }
}
