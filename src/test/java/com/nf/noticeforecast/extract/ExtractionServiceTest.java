package com.nf.noticeforecast.extract;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.nf.noticeforecast.attachment.AttachmentCollector;
import com.nf.noticeforecast.extract.card.Card;
import com.nf.noticeforecast.notice.ExtractionReason;
import com.nf.noticeforecast.notice.ExtractionStatus;
import com.nf.noticeforecast.notice.Notice;
import com.nf.noticeforecast.notice.NoticeChangeRepository;
import com.nf.noticeforecast.notice.NoticeRepository;
import com.nf.noticeforecast.push.NoticeAlerts;
import com.nf.noticeforecast.push.PushLogRepository;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

class ExtractionServiceTest {

    private final NoticeRepository noticeRepository = mock(NoticeRepository.class);
    private final NoticeChangeRepository noticeChangeRepository = mock(NoticeChangeRepository.class);
    private final PushLogRepository pushLogRepository = mock(PushLogRepository.class);
    private final NoticeAlerts noticeAlerts = mock(NoticeAlerts.class);
    private final CardExtractor extractor = mock(CardExtractor.class);
    private final AttachmentCollector attachmentCollector = mock(AttachmentCollector.class);
    private final LlmProperties llmProperties = new LlmProperties("test-key", "claude-haiku-5-5", "medium", 4096);

    private ExtractionService service() {
        PlatformTransactionManager txManager = mock(PlatformTransactionManager.class);
        when(txManager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        return new ExtractionService(noticeRepository, noticeChangeRepository, pushLogRepository, noticeAlerts, extractor,
                attachmentCollector, llmProperties, new TransactionTemplate(txManager),
                new ExtractionWindow(mock(com.nf.noticeforecast.forecast.TermCalendarRepository.class)),
                new com.nf.noticeforecast.notice.DepartmentDirectory(
                        mock(com.nf.noticeforecast.notice.NoticeSourceRepository.class)));
    }

    private static Notice pendingNotice(long id, String bodyHash) {
        Notice notice = Notice.builder()
                .sourceId(1L)
                .articleNo(id)
                .title("공지 " + id)
                .department("학생지원팀")
                .postedAt(Instant.parse("2026-11-27T00:00:00Z"))
                .sourceUrl("https://www.catholic.ac.kr/notice/" + id)
                .bodyText("재학생 대상 신청 안내입니다.")
                .bodyHash(bodyHash)
                .attachments(List.of())
                .extractionStatus(ExtractionStatus.PENDING)
                .now(Instant.parse("2026-11-27T00:00:00Z"))
                .build();
        ReflectionTestUtils.setField(notice, "id", id);
        return notice;
    }

    private static Card sampleCard() {
        return new Card("요약", true, List.of(), List.of(), List.of(), null);
    }

    private static Notice doneNotice(long id) {
        Notice notice = pendingNotice(id, "h" + id);
        notice.applyCard(sampleCard(), null, false, Instant.parse("2026-11-27T01:00:00Z"));
        return notice;
    }

    @Test
    void 일괄_재추출_대상은_kind가_없는_예전_카드만이다() {
        Card upgraded = new Card("요약", true, List.of(), List.of(), List.of(), null, "INFO", "GENERAL", null);
        when(noticeRepository.findCardRowsPostedSince(any())).thenReturn(List.of(
                new com.nf.noticeforecast.notice.NoticeCardRow(1L, 1L, sampleCard()),
                new com.nf.noticeforecast.notice.NoticeCardRow(2L, 1L, upgraded)));

        assertThat(service().outdatedCardIds(Instant.parse("2026-11-29T00:00:00Z"))).containsExactly(1L);
    }

    @Test
    void 일괄_재추출은_알림과_변경_기록_없이_카드만_바꾼다() {
        Notice done = doneNotice(1L);
        int revisionBefore = done.getRevision();
        Card upgraded = new Card("요약", true,
                List.of(new com.nf.noticeforecast.extract.card.CardCondition("GRADE", "IN", List.of("4"), "근거", "본문")),
                List.of(), List.of(), null, "INFO", "GENERAL", null);
        when(noticeRepository.findById(1L)).thenReturn(Optional.of(done));
        when(extractor.extract(any(), any())).thenReturn(new CardExtractor.Extracted(upgraded, null, "haiku", 1));

        ExtractionService.BatchReport report = service().runBatch("re-extraction", () -> List.of(1L), true, true);

        assertThat(report.extracted()).isEqualTo(1);
        assertThat(done.getCard().kind()).isEqualTo("INFO");
        assertThat(done.getKind()).isEqualTo("INFO");
        assertThat(done.getExtractionModel()).isEqualTo("haiku");
        assertThat(done.getRevision()).isEqualTo(revisionBefore);
        assertThat(done.getChangeSummary()).isNull();
        verify(noticeChangeRepository, never()).saveAll(any());
        verify(noticeAlerts, never()).onCardSaved(any(), any(), any());
    }

    @Test
    void 다른_추출이_돌고_있으면_일괄_재추출을_시작하지_않는다() {
        ExtractionService service = service();
        ReflectionTestUtils.setField(service, "batchRunning", new java.util.concurrent.atomic.AtomicBoolean(true));

        assertThat(service.startReExtractOutdated()).isNull();
        verify(noticeRepository, never()).findCardRowsPostedSince(any());
    }

    @Test
    void noticeIds와_all_모드_후보_조회와_잘못된_요청_400을_검사한다() {
        ExtractionService service = service();
        Instant now = Instant.parse("2026-11-29T10:00:00Z");
        Instant cutoff = Instant.parse("2026-11-29T09:00:00Z");

        when(noticeRepository.findReExtractIdsByIds(List.of(14L, 53L), cutoff)).thenReturn(List.of(53L, 14L));
        assertThat(service.selectReExtractIds(
                new com.nf.noticeforecast.internal.dto.BulkReExtractRequest(List.of(14L, 53L), null, null),
                now, cutoff)).containsExactly(53L, 14L);

        when(noticeRepository.findAllCardIdsPostedSince(any(), eq(cutoff))).thenReturn(List.of(100L, 99L));
        assertThat(service.selectReExtractIds(
                new com.nf.noticeforecast.internal.dto.BulkReExtractRequest(null, true, null),
                now, cutoff)).containsExactly(100L, 99L);

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> ExtractionService.validateRequest(
                new com.nf.noticeforecast.internal.dto.BulkReExtractRequest(List.of(1L), true, null)))
                .isInstanceOf(com.nf.noticeforecast.global.error.InvalidFieldException.class);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> ExtractionService.validateRequest(
                new com.nf.noticeforecast.internal.dto.BulkReExtractRequest(List.of(), null, null)))
                .isInstanceOf(com.nf.noticeforecast.global.error.InvalidFieldException.class);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> ExtractionService.validateRequest(
                new com.nf.noticeforecast.internal.dto.BulkReExtractRequest(null, false, null)))
                .isInstanceOf(com.nf.noticeforecast.global.error.InvalidFieldException.class);
    }

    @Test
    void 재추출_중_cutoff_이후에_이미_추출된_공지는_건너뛴다() {
        Instant cutoff = Instant.parse("2026-11-29T01:00:00Z");
        Notice alreadyDone = pendingNotice(1L, "h1");
        alreadyDone.applyCard(sampleCard(), null, false, Instant.parse("2026-11-29T01:05:00Z"));
        Notice needsUpgrade = pendingNotice(2L, "h2");
        needsUpgrade.applyCard(sampleCard(), null, false, Instant.parse("2026-11-28T01:00:00Z"));

        Card upgraded = new Card("요약", true, List.of(), List.of(), List.of(), null, "INFO", "GENERAL", null);
        when(noticeRepository.findById(1L)).thenReturn(Optional.of(alreadyDone));
        when(noticeRepository.findById(2L)).thenReturn(Optional.of(needsUpgrade));
        when(extractor.extract(any(), any())).thenReturn(new CardExtractor.Extracted(upgraded, null, "haiku", 1));

        ExtractionService.BatchReport report = service().runBatch(
                "re-extraction", () -> List.of(1L, 2L), true, true, cutoff);

        assertThat(report.extracted()).isEqualTo(1);
        assertThat(alreadyDone.getCard().kind()).isNull();
        assertThat(needsUpgrade.getCard().kind()).isEqualTo("INFO");
        verify(extractor, org.mockito.Mockito.times(1)).extract(any(), any());
    }

    @Test
    void 대상이_없으면_시작하지_않고_잠금을_풀어_둔다() {
        ExtractionService service = service();
        when(noticeRepository.findCardRowsPostedSince(any())).thenReturn(List.of());

        assertThat(service.startReExtractOutdated()).isZero();
        assertThat(((java.util.concurrent.atomic.AtomicBoolean) ReflectionTestUtils.getField(service, "batchRunning"))
                .get()).isFalse();
    }

    @Test
    void preservesSeriesIdUpdatedDuringExtraction() {
        Notice initial = pendingNotice(1L, "hash-1");
        Notice freshWithSeries = pendingNotice(1L, "hash-1");
        ReflectionTestUtils.setField(freshWithSeries, "seriesId", 99L);

        when(noticeRepository.findExtractionCandidateIds(any())).thenReturn(List.of(1L));
        when(noticeRepository.findById(1L)).thenReturn(Optional.of(initial), Optional.of(freshWithSeries));
        when(extractor.extract(any(), any())).thenReturn(new CardExtractor.Extracted(sampleCard(), null, "haiku", 1));

        ExtractionService.BatchReport report = service().extractPending();

        assertThat(report.extracted()).isEqualTo(1);
        assertThat(freshWithSeries.getSeriesId()).isEqualTo(99L);
        assertThat(freshWithSeries.getExtractionStatus()).isEqualTo(ExtractionStatus.DONE);
        verify(noticeRepository).save(freshWithSeries);
        verify(noticeRepository, never()).save(initial);
    }

    @Test
    void skipsSavingWhenBodyHashChangedDuringExtraction() {
        Notice initial = pendingNotice(1L, "hash-old");
        Notice modified = pendingNotice(1L, "hash-new");

        when(noticeRepository.findExtractionCandidateIds(any())).thenReturn(List.of(1L));
        when(noticeRepository.findById(1L)).thenReturn(Optional.of(initial), Optional.of(modified));
        when(extractor.extract(any(), any())).thenReturn(new CardExtractor.Extracted(sampleCard(), null, "haiku", 1));

        service().extractPending();

        assertThat(modified.getExtractionStatus()).isEqualTo(ExtractionStatus.PENDING);
        verify(noticeRepository, never()).save(any());
        verify(noticeAlerts, never()).onCardSaved(any(), any(), any());
    }

    @Test
    void stopsBatchImmediatelyOnRetryLater() {
        Notice n1 = pendingNotice(1L, "h1");
        Notice n2 = pendingNotice(2L, "h2");
        when(noticeRepository.findExtractionCandidateIds(any())).thenReturn(List.of(1L, 2L));
        when(noticeRepository.findById(1L)).thenReturn(Optional.of(n1));
        when(noticeRepository.findById(2L)).thenReturn(Optional.of(n2));
        when(extractor.extract(any(), any())).thenReturn(new CardExtractor.RetryLater("429"));

        ExtractionService.BatchReport report = service().extractPending();

        assertThat(report.retryLater()).isEqualTo(1);
        verify(extractor, times(1)).extract(any(), any());
        verify(noticeRepository, never()).findById(2L);
        assertThat(n1.getExtractionStatus()).isEqualTo(ExtractionStatus.PENDING);
    }

    @Test
    void skipsNoticeRejectedWith400AndContinues() {
        Notice n1 = pendingNotice(1L, "h1");
        Notice n2 = pendingNotice(2L, "h2");
        when(noticeRepository.findExtractionCandidateIds(any())).thenReturn(List.of(1L, 2L));
        when(noticeRepository.findById(1L)).thenReturn(Optional.of(n1));
        when(noticeRepository.findById(2L)).thenReturn(Optional.of(n2));
        when(extractor.extract(any(), any())).thenReturn(new CardExtractor.RetryLater("400", true),
                new CardExtractor.RetryLater("429"));

        ExtractionService.BatchReport report = service().extractPending();

        assertThat(report.retryLater()).isEqualTo(2);
        verify(extractor, times(2)).extract(any(), any());
        assertThat(n1.getExtractionStatus()).isEqualTo(ExtractionStatus.PENDING);
    }

    @Test
    void stopsBatchAfterConsecutiveRejectedRequests() {
        List<Long> ids = List.of(1L, 2L, 3L, 4L);
        when(noticeRepository.findExtractionCandidateIds(any())).thenReturn(ids);
        for (Long id : ids) {
            when(noticeRepository.findById(id)).thenReturn(Optional.of(pendingNotice(id, "h" + id)));
        }
        when(extractor.extract(any(), any())).thenReturn(new CardExtractor.RetryLater("400", true));

        ExtractionService.BatchReport report = service().extractPending();

        assertThat(report.retryLater()).isEqualTo(ExtractionService.MAX_CONSECUTIVE_REJECTED);
        verify(extractor, times(ExtractionService.MAX_CONSECUTIVE_REJECTED)).extract(any(), any());
        verify(noticeRepository, never()).findById(4L);
    }

    @Test
    void marksNeedsOriginalOnInputTooLong() {
        Notice n1 = pendingNotice(1L, "h1");
        when(noticeRepository.findExtractionCandidateIds(any())).thenReturn(List.of(1L));
        when(noticeRepository.findById(1L)).thenReturn(Optional.of(n1), Optional.of(n1));
        when(extractor.extract(any(), any())).thenReturn(
                new CardExtractor.Rejected(List.of("너무 김"), 1, ExtractionReason.ATTACHMENT_UNREADABLE));

        ExtractionService.BatchReport report = service().extractPending();

        assertThat(report.needsOriginal()).isEqualTo(1);
        assertThat(n1.getExtractionStatus()).isEqualTo(ExtractionStatus.NEEDS_ORIGINAL);
        assertThat(n1.getExtractionReason()).isEqualTo(ExtractionReason.ATTACHMENT_UNREADABLE);
        verify(noticeRepository).save(n1);
    }

    @Test
    void continuesBatchAfterUnexpectedExceptionOnOneNotice() {
        Notice n1 = pendingNotice(1L, "h1");
        Notice n2 = pendingNotice(2L, "h2");
        when(noticeRepository.findExtractionCandidateIds(any())).thenReturn(List.of(1L, 2L));
        when(noticeRepository.findById(1L)).thenReturn(Optional.of(n1));
        when(noticeRepository.findById(2L)).thenReturn(Optional.of(n2), Optional.of(n2));
        when(extractor.extract(any(), any()))
                .thenThrow(new RuntimeException("boom"))
                .thenReturn(new CardExtractor.Extracted(sampleCard(), null, "haiku", 1));

        ExtractionService.BatchReport report = service().extractPending();

        assertThat(report.extracted()).isEqualTo(1);
        assertThat(n2.getExtractionStatus()).isEqualTo(ExtractionStatus.DONE);
        verify(noticeRepository).save(eq(n2));
    }

    @Test
    void 가상_변경_상태에서_재추출되면_가상_변경과_알림_기록을_함께_지운다() {
        Notice notice = doneNotice(10L);
        Card simulatedCard = new Card("요약", true, List.of(),
                List.of(new com.nf.noticeforecast.extract.card.ScheduleItem(
                        "APPLY_END", "신청 마감", "2026-11-30", true, "NOTICE")),
                List.of(), null);
        notice.applySimulatedCard(simulatedCard, Instant.parse("2026-11-29T15:00:00Z"), true,
                Instant.parse("2026-11-28T00:00:00Z"));
        assertThat(notice.isSimulated()).isTrue();
        assertThat(notice.getRevision()).isEqualTo(2);

        Card recrawled = new Card("새 요약", true, List.of(),
                List.of(new com.nf.noticeforecast.extract.card.ScheduleItem(
                        "APPLY_END", "신청 마감", "2026-12-05", true, "NOTICE")),
                List.of(), null);
        when(noticeRepository.findById(10L)).thenReturn(Optional.of(notice));
        when(extractor.extract(any(), any())).thenReturn(new CardExtractor.Extracted(
                recrawled, new CardExtractor.Deadline(Instant.parse("2026-12-04T15:00:00Z"), true), "haiku", 1));

        service().reExtract(10L);

        assertThat(notice.isSimulated()).isFalse();
        assertThat(notice.getRevision()).isEqualTo(2);
        verify(noticeChangeRepository).deleteAllByNoticeIdAndSimulatedTrue(10L);
        verify(pushLogRepository).deleteAllByNoticeIdAndSimulatedTrue(10L);
        verify(noticeAlerts).onCardSaved(eq(notice), any(), any());
    }

    @Test
    void 가상_변경_상태에서_원문_확인_필요가_되면_원본_상태로_돌리고_가상_기록을_지운다() {
        Notice notice = doneNotice(11L);
        Instant originalDeadline = notice.getDeadlineAt();
        boolean originalAllDay = notice.isDeadlineAllDay();
        Card simulatedCard = new Card("요약", true, List.of(),
                List.of(new com.nf.noticeforecast.extract.card.ScheduleItem(
                        "APPLY_END", "신청 마감", "2026-11-30", true, "NOTICE")),
                List.of(), null);
        notice.applySimulatedCard(simulatedCard, Instant.parse("2026-11-29T15:00:00Z"), true,
                Instant.parse("2026-11-28T00:00:00Z"));
        assertThat(notice.isSimulated()).isTrue();
        assertThat(notice.getRevision()).isEqualTo(2);
        assertThat(notice.getChangeSummary()).isNotNull();
        assertThat(notice.getDeadlineAt()).isEqualTo(Instant.parse("2026-11-29T15:00:00Z"));
        assertThat(notice.isDeadlineAllDay()).isTrue();

        when(noticeRepository.findById(11L)).thenReturn(Optional.of(notice));
        when(extractor.extract(any(), any())).thenReturn(
                new CardExtractor.Rejected(List.of("읽을 수 없음"), 1, ExtractionReason.IMAGE_ONLY));

        service().reExtract(11L);

        assertThat(notice.isSimulated()).isFalse();
        assertThat(notice.getExtractionStatus()).isEqualTo(ExtractionStatus.NEEDS_ORIGINAL);
        assertThat(notice.getRevision()).isEqualTo(1);
        assertThat(notice.getChangeSummary()).isNull();
        assertThat(notice.getDeadlineAt()).isEqualTo(originalDeadline);
        assertThat(notice.isDeadlineAllDay()).isEqualTo(originalAllDay);
        verify(noticeChangeRepository).deleteAllByNoticeIdAndSimulatedTrue(11L);
        verify(pushLogRepository).deleteAllByNoticeIdAndSimulatedTrue(11L);
    }
}
