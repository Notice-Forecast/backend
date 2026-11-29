package com.nf.noticeforecast.notice;

/** 공지 종류(CLAUDE.md 16.1, 11/29 결정). 값은 카드의 kind와 같다. */
public enum NoticeKind {
    /** 신청형: 신청·모집·서류 제출처럼 학생이 할 행동이 있는 공지 */
    APPLY,
    /** 안내형: 신청할 것이 없는 공지. 신청 없는 행사도 여기 */
    INFO;

    public static NoticeKind from(String value) {
        return value == null ? null : valueOf(value);
    }
}
