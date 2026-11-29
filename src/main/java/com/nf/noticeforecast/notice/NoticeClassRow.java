package com.nf.noticeforecast.notice;

import com.nf.noticeforecast.extract.card.Card;
import java.time.Instant;

/** 종류·분류·닫힘을 다시 계산할 때 쓰는 공지 요약. 본문·첨부 텍스트는 읽지 않는다. */
public record NoticeClassRow(Long id, String title, Card card, Instant postedAt, Instant deadlineAt,
                             boolean deadlineAllDay, String kind, String topic, Instant closesAt) {
}
