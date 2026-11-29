package com.nf.noticeforecast.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.nf.noticeforecast.extract.PrepSchedule;
import com.nf.noticeforecast.extract.PrepScheduleProperties;
import com.nf.noticeforecast.extract.card.Card;
import com.nf.noticeforecast.extract.card.ScheduleItem;
import com.nf.noticeforecast.global.error.BusinessException;
import com.nf.noticeforecast.global.error.ErrorCode;
import com.nf.noticeforecast.global.error.InvalidFieldException;
import com.nf.noticeforecast.internal.dto.SimulateChangeRequest;
import com.nf.noticeforecast.internal.dto.SimulateChangeResponse;
import com.nf.noticeforecast.notice.ExtractionStatus;
import com.nf.noticeforecast.notice.Notice;
import com.nf.noticeforecast.notice.NoticeChange;
import com.nf.noticeforecast.notice.NoticeChangeRepository;
import com.nf.noticeforecast.notice.NoticeRepository;
import com.nf.noticeforecast.push.NoticeAlerts;
import com.nf.noticeforecast.push.PushLogRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

class SimulateChangeServiceTest {

    private static final Instant NOW = Instant.parse("2026-11-29T08:00:00Z");

    private final NoticeRepository noticeRepository = mock(NoticeRepository.class);
    private final NoticeChangeRepository noticeChangeRepository = mock(NoticeChangeRepository.class);
    private final PushLogRepository pushLogRepository = mock(PushLogRepository.class);
    private final NoticeAlerts noticeAlerts = mock(NoticeAlerts.class);

    private SimulateChangeService service() {
        PlatformTransactionManager txManager = mock(PlatformTransactionManager.class);
        when(txManager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        return new SimulateChangeService(
                noticeRepository, noticeChangeRepository, pushLogRepository,
                new PrepSchedule(PrepScheduleProperties.defaults()), noticeAlerts,
                new TransactionTemplate(txManager), Clock.fixed(NOW, ZoneOffset.UTC));
    }

    private static Notice doneNotice(long id) {
        Notice notice = Notice.builder()
                .sourceId(1L).articleNo(100L).title("계절학기 수강신청")
                .postedAt(Instant.parse("2026-11-10T15:00:00Z"))
                .sourceUrl("https://www.catholic.ac.kr/100").attachments(List.of())
                .extractionStatus(ExtractionStatus.PENDING).now(Instant.parse("2026-11-10T15:00:00Z"))
                .build();
        ReflectionTestUtils.setField(notice, "id", id);
        Card card = new Card("요약", true, List.of(),
                List.of(new ScheduleItem("APPLY_END", "신청 마감", "2026-11-16T18:00:00+09:00", false, "NOTICE")),
                List.of(), null, "APPLY", "ACADEMIC", null);
        notice.applyCard(card, Instant.parse("2026-11-16T09:00:00Z"), false, "claude-haiku-5-5",
                Instant.parse("2026-11-11T00:00:00Z"));
        return notice;
    }

    @Test
    @SuppressWarnings("unchecked")
    void 가상_변경은_일정을_바꾸고_변경_기록과_알림을_남기며_되돌리면_원래대로_복구한다() {
        Notice notice = doneNotice(10L);
        Card originalCard = notice.getCard();
        Instant originalDeadline = notice.getDeadlineAt();
        when(noticeRepository.findById(10L)).thenReturn(Optional.of(notice));

        SimulateChangeService service = service();
        SimulateChangeResponse simulated = service.simulate(10L,
                new SimulateChangeRequest("APPLY_END", "2026-11-18T18:00:00+09:00"));

        assertThat(simulated.revision()).isEqualTo(2);
        assertThat(simulated.isSimulated()).isTrue();
        assertThat(simulated.changeSummary()).contains("11/16 18:00").contains("11/18 18:00");
        assertThat(notice.getDeadlineAt()).isEqualTo(Instant.parse("2026-11-18T09:00:00Z"));
        assertThat(notice.originalCardOrCurrent()).isEqualTo(originalCard);
        assertThat(notice.originalRevisionOrCurrent()).isEqualTo(1);

        ArgumentCaptor<List<NoticeChange>> captor = ArgumentCaptor.forClass(List.class);
        verify(noticeChangeRepository).saveAll(captor.capture());
        assertThat(captor.getValue()).hasSize(1);
        assertThat(captor.getValue().getFirst().isSimulated()).isTrue();
        verify(noticeAlerts).sendChanged(notice);

        // 두 번째 가상 변경 후 되돌려도 최초 원본으로 복구된다.
        service.simulate(10L, new SimulateChangeRequest("DOCUMENT", "2026-11-19"));
        assertThat(notice.getRevision()).isEqualTo(3);

        SimulateChangeResponse reverted = service.revert(10L);

        assertThat(reverted.isSimulated()).isFalse();
        assertThat(reverted.revision()).isEqualTo(1);
        assertThat(reverted.changeSummary()).isNull();
        assertThat(notice.getCard()).isEqualTo(originalCard);
        assertThat(notice.getDeadlineAt()).isEqualTo(originalDeadline);
        verify(noticeChangeRepository).deleteAllByNoticeIdAndSimulatedTrue(10L);
        verify(pushLogRepository).deleteAllByNoticeIdAndSimulatedTrue(10L);
    }

    @Test
    void 원문이_바뀌어_재추출되면_가상_변경_전_원본과_비교하고_가상_상태가_꺼진다() {
        Notice notice = doneNotice(11L);
        Card original = notice.getCard();
        when(noticeRepository.findById(11L)).thenReturn(Optional.of(notice));
        service().simulate(11L, new SimulateChangeRequest("APPLY_END", "2026-11-20"));
        assertThat(notice.isSimulated()).isTrue();
        assertThat(notice.getRevision()).isEqualTo(2);

        // 재추출 결과가 원본과 같으면 가짜 변경이 생기지 않고 원래 revision(1)으로 돌아간다.
        var noChanges = notice.applyCard(original, Instant.parse("2026-11-16T09:00:00Z"), false, "claude-haiku-5-5", NOW);
        assertThat(noChanges).isEmpty();
        assertThat(notice.isSimulated()).isFalse();
        assertThat(notice.getRevision()).isEqualTo(1);
        assertThat(notice.getChangeSummary()).isNull();

        // 가상 변경 상태에서 실제로 다른 카드로 재추출되면 원본 기준으로 revision이 1만 오른다(1 -> 2).
        service().simulate(11L, new SimulateChangeRequest("APPLY_END", "2026-11-20"));
        Card recrawled = new Card("새 요약", true, List.of(),
                List.of(new ScheduleItem("APPLY_END", "신청 마감", "2026-11-25", true, "NOTICE")),
                List.of(), null, "APPLY", "ACADEMIC", null);
        var realChanges = notice.applyCard(recrawled, Instant.parse("2026-11-24T15:00:00Z"), true, "claude-haiku-5-5", NOW);

        assertThat(realChanges).hasSize(1);
        assertThat(notice.isSimulated()).isFalse();
        assertThat(notice.getRevision()).isEqualTo(2);
        assertThat(notice.originalCardOrCurrent()).isEqualTo(recrawled);
    }

    @Test
    void 카드가_없는_공지는_409_SIMULATION_NOT_ALLOWED다() {
        Notice pending = Notice.builder()
                .sourceId(1L).articleNo(101L).title("원문 확인 필요")
                .postedAt(NOW).sourceUrl("https://www.catholic.ac.kr/101").attachments(List.of())
                .extractionStatus(ExtractionStatus.NEEDS_ORIGINAL).now(NOW)
                .build();
        ReflectionTestUtils.setField(pending, "id", 12L);
        when(noticeRepository.findById(12L)).thenReturn(Optional.of(pending));

        assertThatThrownBy(() -> service().simulate(12L, new SimulateChangeRequest("APPLY_END", "2026-11-20")))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.SIMULATION_NOT_ALLOWED);
    }

    @Test
    void 허용되지_않은_field나_잘못된_after_형식은_400이다() {
        SimulateChangeService service = service();

        assertThatThrownBy(() -> service.simulate(10L, new SimulateChangeRequest("PREP_START", "2026-11-20")))
                .isInstanceOf(InvalidFieldException.class);
        assertThatThrownBy(() -> service.simulate(10L, new SimulateChangeRequest("APPLY_END", "내일")))
                .isInstanceOf(InvalidFieldException.class);
        verify(noticeRepository, never()).findById(any());
    }
}
