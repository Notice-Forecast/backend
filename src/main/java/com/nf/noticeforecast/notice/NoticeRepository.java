package com.nf.noticeforecast.notice;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface NoticeRepository extends JpaRepository<Notice, Long> {

    boolean existsBySourceIdAndArticleNo(Long sourceId, Long articleNo);

    Optional<Notice> findBySourceIdAndArticleNo(Long sourceId, Long articleNo);

    @Query("""
            select n from Notice n
            where n.bodyHash is not null
              and ((n.deadlineAllDay = false and n.deadlineAt > :now)
                   or (n.deadlineAllDay = true and n.deadlineAt >= :todayStart)
                   or exists (select 1 from NoticeStatus s where s.noticeId = n.id and s.status = 'PLANNED'))
            """)
    /** @param todayStart 오늘 00:00 KST. 날짜만 있는 마감은 그날이 끝날 때까지 마감 전이다. */
    List<Notice> findStillActive(Instant now, Instant todayStart);

    /**
     * AI 추출 후보 ID: 아직 추출하지 않은 최근 글(CLAUDE.md 8.1). 본문 해시가 없는 글은 상세를 받지 않은 과거 이력이라 뺀다.
     * 본문 전체를 한 번에 메모리에 올리지 않고 ID만 먼저 읽는다.
     */
    @Query("""
            select n.id from Notice n
            where n.extractionStatus = 'PENDING'
              and n.bodyHash is not null
              and n.postedAt >= :since
            order by n.postedAt desc
            """)
    List<Long> findExtractionCandidateIds(Instant since);

    /** 계열 판별용. 본문 없이 제목·부서·게시일만 읽는다. 과거 이력도 포함한다. */
    @Query("""
            select new com.nf.noticeforecast.notice.NoticeTitleRow(n.id, n.seriesId, n.title, n.department, n.category,
                n.postedAt)
            from Notice n
            order by n.postedAt asc, n.id asc
            """)
    List<NoticeTitleRow> findAllTitles();

    @Transactional
    @Modifying
    @Query("update Notice n set n.seriesId = :seriesId where n.id = :noticeId")
    void assignSeries(Long noticeId, Long seriesId);

    /** 계열별 회차 수와 첫·마지막 게시일. [seriesId, count, minPostedAt, maxPostedAt] */
    @Query("""
            select n.seriesId, count(n), min(n.postedAt), max(n.postedAt)
            from Notice n
            where n.seriesId is not null
            group by n.seriesId
            having count(n) >= :minRounds
            """)
    List<Object[]> countRoundsBySeries(long minRounds);

    record SeriesStats(long rounds, Instant firstPostedAt, Instant lastPostedAt) {
    }

    @Query("""
            select new com.nf.noticeforecast.notice.NoticeRepository$SeriesStats(
                count(n), min(n.postedAt), max(n.postedAt))
            from Notice n
            where n.seriesId = :seriesId
            """)
    SeriesStats summarizeSeries(Long seriesId);

    @Query("""
            select new com.nf.noticeforecast.notice.NoticeTitleRow(n.id, n.seriesId, n.title, n.department, n.category,
                n.postedAt)
            from Notice n
            where n.seriesId = :seriesId
            order by n.postedAt asc, n.id asc
            """)
    List<NoticeTitleRow> findTitlesBySeries(Long seriesId);

    @Transactional
    @Modifying
    @Query("update Notice n set n.seriesId = :to where n.seriesId = :from")
    int moveSeries(Long from, Long to);

    @Query("""
            select new com.nf.noticeforecast.notice.NoticeAlertRow(n.id, n.title, n.department, n.deadlineAt,
                n.deadlineAllDay, n.revision, n.card)
            from Notice n
            where n.id in :ids
            """)
    List<NoticeAlertRow> findAlertRows(java.util.Collection<Long> ids);

    @Query("""
            select new com.nf.noticeforecast.notice.ForecastNoticeRow(
                n.id, n.seriesId, n.sourceId, n.title, n.postedAt, n.card)
            from Notice n
            where n.seriesId in :seriesIds
            order by n.postedAt asc, n.id asc
            """)
    List<ForecastNoticeRow> findForecastNoticesBySeriesIds(java.util.Collection<Long> seriesIds);

    /** 알림량 실측용(CLAUDE.md 15.2). 이 시각 이후 게시되어 카드가 있는 공지. 본문은 읽지 않는다. */
    @Query("""
            select new com.nf.noticeforecast.notice.NoticeCardRow(n.id, n.sourceId, n.card)
            from Notice n
            where n.extractionStatus = 'DONE'
              and n.card is not null
              and n.postedAt >= :since
            order by n.postedAt desc, n.id desc
            """)
    List<NoticeCardRow> findCardRowsPostedSince(Instant since);

    /** 직전 회차 비교용. 본문 없이 카드만 읽는다. */
    @Query("""
            select new com.nf.noticeforecast.notice.NoticeCardRow(n.id, n.sourceId, n.card)
            from Notice n
            where n.id = :id
            """)
    Optional<NoticeCardRow> findCardRowById(Long id);

    /** 종류·분류·닫힘 채우기용(NoticeClassificationBackfill). 목록에 나오는 공지만 본문 없이 읽는다. */
    @Query("""
            select new com.nf.noticeforecast.notice.NoticeClassRow(n.id, n.title, n.card, n.postedAt, n.deadlineAt,
                n.deadlineAllDay, n.kind, n.topic, n.closesAt)
            from Notice n
            where n.bodyHash is not null or n.extractionStatus <> 'PENDING'
            """)
    List<NoticeClassRow> findClassRows();

    /** 이 세 열만 고친다. 엔티티 전체를 저장하면 그 사이 크롤러가 바꾼 값을 덮어쓸 수 있어서다. */
    @Modifying
    @Transactional
    @Query("update Notice n set n.kind = :kind, n.topic = :topic, n.closesAt = :closesAt where n.id = :id")
    int updateClassification(Long id, String kind, String topic, Instant closesAt);

    /** 최근 N일 새 공지 수(알림 내역 newNoticesLastWeek). 목록 노출 규칙과 같게 본문 없는 과거 이력은 뺀다. */
    @Query("""
            select count(n) from Notice n
            where n.sourceId in :sourceIds
              and n.postedAt >= :since
              and (n.bodyHash is not null or n.extractionStatus <> 'PENDING')
            """)
    long countVisiblePostedSince(java.util.Collection<Long> sourceIds, Instant since);

    /** extraction_model 열 도입 전 기존 카드(모두 Haiku 5.5로 추출)의 모델명을 한 번 채운다(11/29 결정). */
    @Modifying
    @Transactional
    @Query("""
            update Notice n set n.extractionModel = :model
            where n.extractionStatus = 'DONE' and n.card is not null and n.extractionModel is null
            """)
    int backfillExtractionModel(String model);

    /** extraction_reason 열 도입 전 초기 NEEDS_ORIGINAL 공지 조회(11/29 결정). */
    @Query("""
            select new com.nf.noticeforecast.notice.NoticeTitleRow(n.id, n.seriesId, n.title, n.department, n.category,
                n.postedAt)
            from Notice n
            where n.extractionStatus = 'NEEDS_ORIGINAL'
              and n.extractionReason is null
            """)
    List<NoticeTitleRow> findNeedsOriginalWithoutReason();

    /** extraction_reason이 비어 있는 NEEDS_ORIGINAL 행의 사유만 한 번 채운다(11/29 결정). */
    @Modifying
    @Transactional
    @Query("""
            update Notice n set n.extractionReason = :reason
            where n.id = :id and n.extractionStatus = 'NEEDS_ORIGINAL' and n.extractionReason is null
            """)
    int backfillExtractionReason(Long id, String reason);

    /** 지정한 공지 중 본문이 있고 cutoff보다 전에 추출된 공지 ID를 최신 게시순으로 조회(프롬프트 보정 재추출용). */
    @Query("""
            select n.id from Notice n
            where n.id in :ids
              and n.bodyHash is not null
              and (n.extractedAt is null or n.extractedAt < :extractedBefore)
            order by n.postedAt desc, n.id desc
            """)
    List<Long> findReExtractIdsByIds(java.util.Collection<Long> ids, Instant extractedBefore);

    /** 추출 범위 안의 카드 있는 공지 중 cutoff보다 전에 추출된 공지 ID를 최신 게시순으로 조회(전체 재추출용). */
    @Query("""
            select n.id from Notice n
            where n.extractionStatus = 'DONE'
              and n.card is not null
              and n.bodyHash is not null
              and n.postedAt >= :since
              and (n.extractedAt is null or n.extractedAt < :extractedBefore)
            order by n.postedAt desc, n.id desc
            """)
    List<Long> findAllCardIdsPostedSince(Instant since, Instant extractedBefore);
}
