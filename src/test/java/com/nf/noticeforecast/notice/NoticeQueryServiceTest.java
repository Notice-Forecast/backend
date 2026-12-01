package com.nf.noticeforecast.notice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.nf.noticeforecast.attachment.AttachmentText;
import com.nf.noticeforecast.device.Device;
import com.nf.noticeforecast.device.EnrollmentStatus;
import com.nf.noticeforecast.forecast.TermCalendar;
import com.nf.noticeforecast.forecast.TermCalendarRepository;
import com.nf.noticeforecast.notice.dto.NoticeDetailResponse;
import jakarta.persistence.EntityManager;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Path;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

class NoticeQueryServiceTest {

    private static NoticeSource source(long id, String name, SourceKind kind) {
        NoticeSource source = NoticeSource.of(name, "https://" + id + ".catholic.ac.kr", "/notice.do", kind);
        ReflectionTestUtils.setField(source, "id", id);
        return source;
    }

    private static final List<NoticeSource> SOURCES = List.of(
            source(1, "가톨릭대학교", SourceKind.UNIVERSITY),
            source(2, "컴퓨터정보공학부", SourceKind.DEPARTMENT),
            source(3, "공간디자인ㆍ소비자학과", SourceKind.DEPARTMENT),
            source(4, "경영학과", SourceKind.DEPARTMENT));

    private static Device device(String department, List<String> extra) {
        Device device = Device.register("ABCD-EFGH", Instant.parse("2026-11-28T00:00:00Z"));
        if (department != null) {
            device.updateMatchFilter(department, extra, 2, EnrollmentStatus.ENROLLED);
        }
        return device;
    }

    private static Notice notice(Instant deadline, boolean allDay) {
        Notice notice = Notice.builder()
                .sourceId(1L).articleNo(1L).title("공지").postedAt(Instant.parse("2026-11-20T15:00:00Z"))
                .sourceUrl("https://www.catholic.ac.kr").attachments(List.of())
                .deadlineAt(deadline).extractionStatus(ExtractionStatus.PENDING).now(Instant.now())
                .build();
        ReflectionTestUtils.setField(notice, "deadlineAllDay", allDay);
        return notice;
    }

    @Test
    void 기기가_없거나_matchFilter가_없으면_본교만_보인다() {
        assertThat(NoticeQueryService.visibleSourceIds(SOURCES, null)).containsExactly(1L);
        assertThat(NoticeQueryService.visibleSourceIds(SOURCES, device(null, List.of()))).containsExactly(1L);
    }

    @Test
    void 주전공과_추가_전공_학과_사이트가_보이고_가운뎃점_표기는_무시한다() {
        Device device = device("컴퓨터정보공학부", List.of("공간디자인·소비자학과"));

        assertThat(NoticeQueryService.visibleSourceIds(SOURCES, device)).containsExactlyInAnyOrder(1L, 2L, 3L);
    }

    @Test
    void 시각이_있는_마감은_초까지_날짜만_있는_마감은_날짜만_내보낸다() {
        assertThat(NoticeQueryService.deadlineText(notice(Instant.parse("2026-11-21T08:00:00Z"), false)))
                .isEqualTo("2026-11-21T17:00:00+09:00");
        assertThat(NoticeQueryService.deadlineText(notice(Instant.parse("2026-11-20T15:00:00Z"), true)))
                .isEqualTo("2026-11-21");
        assertThat(NoticeQueryService.deadlineText(notice(null, false))).isNull();
    }

    @Test
    void cursor는_게시일과_id를_되돌린다() {
        NoticeCursor cursor = new NoticeCursor(Instant.parse("2026-11-20T15:00:00Z"), 1024L);

        assertThat(NoticeCursor.decode(cursor.encode())).isEqualTo(cursor);
        assertThatThrownBy(() -> NoticeCursor.decode("!!")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void updatedSince는_공백으로_바뀐_플러스와_Z_형식도_읽는다() {
        Instant expected = Instant.parse("2026-11-27T15:00:00Z");

        assertThat(NoticeQueryService.parseUpdatedSince("2026-11-28T00:00:00+09:00")).isEqualTo(expected);
        assertThat(NoticeQueryService.parseUpdatedSince("2026-11-28T00:00:00 09:00")).isEqualTo(expected);
        assertThat(NoticeQueryService.parseUpdatedSince("2026-11-27T15:00:00Z")).isEqualTo(expected);
        assertThat(NoticeQueryService.parseUpdatedSince(null)).isNull();
        assertThatThrownBy(() -> NoticeQueryService.parseUpdatedSince("어제"))
                .isInstanceOf(com.nf.noticeforecast.global.error.InvalidFieldException.class);
    }

    @Test
    @SuppressWarnings({"rawtypes", "unchecked"})
    void 목록_조건은_명단성_공지를_포함하고_과거_이력만_뺀다() {
        NoticeQueryService service = new NoticeQueryService(mock(NoticeRepository.class),
                mock(NoticeSourceRepository.class), mock(NoticeStatusRepository.class),
                mock(NoticeChangeRepository.class), mock(TermCalendarRepository.class),
                mock(EntityManager.class), Clock.systemUTC());
        Root<Notice> root = mock(Root.class);
        Path bodyHashPath = mock(Path.class);
        Path statusPath = mock(Path.class);
        Path sourceIdPath = mock(Path.class);
        when(root.get("bodyHash")).thenReturn(bodyHashPath);
        when(root.get("extractionStatus")).thenReturn(statusPath);
        when(root.get("sourceId")).thenReturn(sourceIdPath);
        CriteriaBuilder cb = mock(CriteriaBuilder.class);
        Predicate bodyNotNull = mock(Predicate.class);
        Predicate notPending = mock(Predicate.class);
        when(cb.isNotNull(bodyHashPath)).thenReturn(bodyNotNull);
        when(cb.notEqual(statusPath, ExtractionStatus.PENDING.name())).thenReturn(notPending);
        when(cb.or(bodyNotNull, notPending)).thenReturn(mock(Predicate.class));
        when(sourceIdPath.in(Set.of(1L))).thenReturn(mock(Predicate.class));
        when(cb.and(any(Predicate[].class))).thenReturn(mock(Predicate.class));

        NoticeQueryService.ListQuery query = new NoticeQueryService.ListQuery(null, false, null, null, false, null, 20, null);
        service.spec(query, null, Set.of(1L), null, Instant.parse("2026-11-28T00:00:00Z"))
                .toPredicate(root, mock(CriteriaQuery.class), cb);

        verify(cb).isNotNull(bodyHashPath);
        verify(cb).notEqual(statusPath, ExtractionStatus.PENDING.name());
        verify(cb).or(bodyNotNull, notPending);
    }

    @Test
    void 상세_응답에_추출_모델과_읽은_첨부_이름과_지난_회차가_들어간다() {
        NoticeRepository noticeRepository = mock(NoticeRepository.class);
        NoticeSourceRepository sourceRepository = mock(NoticeSourceRepository.class);
        NoticeStatusRepository statusRepository = mock(NoticeStatusRepository.class);
        NoticeChangeRepository changeRepository = mock(NoticeChangeRepository.class);
        TermCalendarRepository termRepository = mock(TermCalendarRepository.class);
        NoticeQueryService service = new NoticeQueryService(noticeRepository, sourceRepository, statusRepository,
                changeRepository, termRepository, mock(EntityManager.class), Clock.systemUTC());

        Notice current = Notice.builder()
                .sourceId(1L).articleNo(300L).title("[학사지원팀] 2026-2 계절학기 신청")
                .department("학사지원팀").postedAt(Instant.parse("2026-11-16T15:00:00Z"))
                .sourceUrl("https://www.catholic.ac.kr/300").attachments(List.of())
                .extractionStatus(ExtractionStatus.PENDING).now(Instant.parse("2026-11-16T15:00:00Z"))
                .build();
        ReflectionTestUtils.setField(current, "id", 10L);
        ReflectionTestUtils.setField(current, "seriesId", 7L);
        current.applyAttachmentTexts(List.of(
                new AttachmentText("신청서.hwp", AttachmentText.Status.READ, "신청서 본문"),
                AttachmentText.of("포스터.png", AttachmentText.Status.UNSUPPORTED),
                new AttachmentText("빈파일.pdf", AttachmentText.Status.READ, "   "),
                AttachmentText.of("명단.pdf", AttachmentText.Status.SKIPPED_ROSTER)),
                Instant.parse("2026-11-16T16:00:00Z"));
        current.applyCard(new com.nf.noticeforecast.extract.card.Card("요약", true, List.of(), List.of(), List.of(), null),
                null, false, "claude-haiku-5-5", Instant.parse("2026-11-16T16:05:00Z"));

        when(noticeRepository.findById(10L)).thenReturn(Optional.of(current));
        when(sourceRepository.findById(1L)).thenReturn(Optional.of(source(1L, "가톨릭대학교", SourceKind.UNIVERSITY)));
        when(changeRepository.findAllByNoticeIdOrderByRevisionDescIdAsc(10L)).thenReturn(List.of());
        when(termRepository.findAll()).thenReturn(List.of(
                TermCalendar.of("2024-2", LocalDate.of(2024, 9, 2), LocalDate.of(2024, 12, 20)),
                TermCalendar.of("2025-1", LocalDate.of(2025, 3, 4), LocalDate.of(2025, 6, 20)),
                TermCalendar.of("2025-2", LocalDate.of(2025, 9, 1), LocalDate.of(2025, 12, 19)),
                TermCalendar.of("2026-1", LocalDate.of(2026, 3, 3), LocalDate.of(2026, 6, 19)),
                TermCalendar.of("2026-2", LocalDate.of(2026, 9, 1), LocalDate.of(2026, 12, 18))));
        when(noticeRepository.findTitlesBySeries(7L)).thenReturn(List.of(
                new NoticeTitleRow(1L, 7L, "[학사지원팀] 2024-2 계절학기", "학사지원팀", "ACADEMIC",
                        Instant.parse("2024-11-19T15:00:00Z")),
                new NoticeTitleRow(2L, 7L, "[학사지원팀] 2025-1 계절학기", "학사지원팀", "ACADEMIC",
                        Instant.parse("2025-05-19T15:00:00Z")),
                new NoticeTitleRow(3L, 7L, "[학사지원팀] 2025-2 계절학기", "학사지원팀", "ACADEMIC",
                        Instant.parse("2025-11-18T15:00:00Z")),
                new NoticeTitleRow(4L, 7L, "[학사지원팀] 2025-2 계절학기 재게시", "학사지원팀", "ACADEMIC",
                        Instant.parse("2025-11-25T15:00:00Z")),
                new NoticeTitleRow(5L, 7L, "[학사지원팀] 2026-1 계절학기 招生公告", "학사지원팀", "ACADEMIC",
                        Instant.parse("2026-05-25T15:00:00Z")),
                new NoticeTitleRow(9L, 7L, "[학사지원팀] 2026-2 계절학기 1차", "학사지원팀", "ACADEMIC",
                        Instant.parse("2026-11-09T15:00:00Z")),
                new NoticeTitleRow(10L, 7L, "[학사지원팀] 2026-2 계절학기 신청", "학사지원팀", "ACADEMIC",
                        Instant.parse("2026-11-16T15:00:00Z"))));

        NoticeDetailResponse detail = service.detail(null, 10L);

        assertThat(detail.extraction().model()).isEqualTo("claude-haiku-5-5");
        assertThat(detail.extraction().readAttachments()).containsExactly("신청서.hwp");
        // 같은 학기(2026-2, id 9)와 재게시(id 4)는 빠지고, 직전 3개 학기 첫 게시만 최신순으로 나온다.
        assertThat(detail.pastRounds()).containsExactly(
                new NoticeDetailResponse.PastRound(5L, "2026-1 계절학기", "2026-05-26"),
                new NoticeDetailResponse.PastRound(3L, "2025-2 계절학기", "2025-11-19"),
                new NoticeDetailResponse.PastRound(2L, "2025-1 계절학기", "2025-05-20"));
        // 직전 회차(id 5)에 카드가 없으면(과거 이력) 게시 시기만 준다.
        assertThat(detail.previousRound()).isNotNull();
        assertThat(detail.previousRound().noticeId()).isEqualTo(5L);
        assertThat(detail.previousRound().differences()).isEmpty();
        assertThat(detail.previousRound().summary()).isEqualTo("지난 회차는 5/26 게시");
    }

    @Test
    void 직전_회차에_카드가_있고_조건이나_서류가_다르면_차이_문구만_내보내고_같으면_생략한다() {
        NoticeRepository noticeRepository = mock(NoticeRepository.class);
        NoticeSourceRepository sourceRepository = mock(NoticeSourceRepository.class);
        NoticeStatusRepository statusRepository = mock(NoticeStatusRepository.class);
        NoticeChangeRepository changeRepository = mock(NoticeChangeRepository.class);
        TermCalendarRepository termRepository = mock(TermCalendarRepository.class);
        NoticeQueryService service = new NoticeQueryService(noticeRepository, sourceRepository, statusRepository,
                changeRepository, termRepository, mock(EntityManager.class), Clock.systemUTC());

        Notice current = Notice.builder()
                .sourceId(1L).articleNo(301L).title("2026-2 계절학기")
                .department("학사지원팀").postedAt(Instant.parse("2026-11-16T15:00:00Z"))
                .sourceUrl("https://www.catholic.ac.kr/301").attachments(List.of())
                .extractionStatus(ExtractionStatus.PENDING).now(Instant.parse("2026-11-16T15:00:00Z"))
                .build();
        ReflectionTestUtils.setField(current, "id", 10L);
        ReflectionTestUtils.setField(current, "seriesId", 7L);
        current.applyCard(new com.nf.noticeforecast.extract.card.Card("요약", true,
                List.of(new com.nf.noticeforecast.extract.card.CardCondition("GPA", "GTE", List.of("3.5"), "3.5", "본문")),
                List.of(new com.nf.noticeforecast.extract.card.ScheduleItem("APPLY_END", "신청 마감",
                        "2026-11-21T17:00:00+09:00", false, "NOTICE")),
                List.of(), null), null, false, "claude-haiku-5-5", Instant.parse("2026-11-16T16:00:00Z"));

        com.nf.noticeforecast.extract.card.Card prevCardDifferent = new com.nf.noticeforecast.extract.card.Card("이전", true,
                List.of(new com.nf.noticeforecast.extract.card.CardCondition("GPA", "GTE", List.of("3.0"), "3.0", "본문")),
                List.of(new com.nf.noticeforecast.extract.card.ScheduleItem("APPLY_END", "신청 마감",
                        "2026-05-30T17:00:00+09:00", false, "NOTICE")),
                List.of(), null);

        when(noticeRepository.findById(10L)).thenReturn(Optional.of(current));
        when(sourceRepository.findById(1L)).thenReturn(Optional.of(source(1L, "가톨릭대학교", SourceKind.UNIVERSITY)));
        when(changeRepository.findAllByNoticeIdOrderByRevisionDescIdAsc(10L)).thenReturn(List.of());
        when(termRepository.findAll()).thenReturn(List.of(
                TermCalendar.of("2026-1", LocalDate.of(2026, 3, 3), LocalDate.of(2026, 6, 19)),
                TermCalendar.of("2026-2", LocalDate.of(2026, 9, 1), LocalDate.of(2026, 12, 18))));
        when(noticeRepository.findTitlesBySeries(7L)).thenReturn(List.of(
                new NoticeTitleRow(5L, 7L, "2026-1 계절학기", "학사지원팀", "ACADEMIC",
                        Instant.parse("2026-05-25T15:00:00Z")),
                new NoticeTitleRow(10L, 7L, "2026-2 계절학기", "학사지원팀", "ACADEMIC",
                        Instant.parse("2026-11-16T15:00:00Z"))));
        when(noticeRepository.findCardRowById(5L)).thenReturn(Optional.of(new NoticeCardRow(5L, 1L, prevCardDifferent)));

        NoticeDetailResponse detail = service.detail(null, 10L);

        assertThat(detail.previousRound()).isNotNull();
        assertThat(detail.previousRound().noticeId()).isEqualTo(5L);
        assertThat(detail.previousRound().differences()).extracting(NoticeDetailResponse.Difference::field)
                .containsExactly(CardDiff.CONDITIONS);
        assertThat(detail.previousRound().summary()).isEqualTo("자격 조건이 바뀌었어요.");

        // 조건·서류가 같으면 previousRound를 생략(null)한다.
        com.nf.noticeforecast.extract.card.Card prevCardSame = new com.nf.noticeforecast.extract.card.Card("이전", true,
                List.of(new com.nf.noticeforecast.extract.card.CardCondition("GPA", "GTE", List.of("3.5"), "3.5", "본문")),
                List.of(new com.nf.noticeforecast.extract.card.ScheduleItem("APPLY_END", "신청 마감",
                        "2026-05-30T17:00:00+09:00", false, "NOTICE")),
                List.of(), null);
        when(noticeRepository.findCardRowById(5L)).thenReturn(Optional.of(new NoticeCardRow(5L, 1L, prevCardSame)));

        assertThat(service.detail(null, 10L).previousRound()).isNull();
    }

    @Test
    void 계열이_없으면_pastRounds는_빈_배열이고_previousRound는_null이다() {
        NoticeRepository noticeRepository = mock(NoticeRepository.class);
        NoticeSourceRepository sourceRepository = mock(NoticeSourceRepository.class);
        NoticeStatusRepository statusRepository = mock(NoticeStatusRepository.class);
        NoticeChangeRepository changeRepository = mock(NoticeChangeRepository.class);
        TermCalendarRepository termRepository = mock(TermCalendarRepository.class);
        NoticeQueryService service = new NoticeQueryService(noticeRepository, sourceRepository, statusRepository,
                changeRepository, termRepository, mock(EntityManager.class), Clock.systemUTC());

        Notice single = notice(null, false);
        ReflectionTestUtils.setField(single, "id", 20L);
        when(noticeRepository.findById(20L)).thenReturn(Optional.of(single));
        when(sourceRepository.findById(1L)).thenReturn(Optional.of(source(1L, "가톨릭대학교", SourceKind.UNIVERSITY)));
        when(changeRepository.findAllByNoticeIdOrderByRevisionDescIdAsc(20L)).thenReturn(List.of());

        NoticeDetailResponse detail = service.detail(null, 20L);

        assertThat(detail.extraction().model()).isNull();
        assertThat(detail.extraction().readAttachments()).isEmpty();
        assertThat(detail.extraction().bodyPreview()).isNull();
        assertThat(detail.pastRounds()).isEmpty();
        assertThat(detail.previousRound()).isNull();
    }

    @Test
    void bodyPreview는_본문_앞_400자까지만_내보내고_비어있으면_null이다() {
        Notice empty = notice(null, false);
        assertThat(NoticeQueryService.bodyPreviewOf(empty)).isNull();

        Notice shortNotice = Notice.builder()
                .sourceId(1L).articleNo(2L).title("공지").postedAt(Instant.parse("2026-11-20T15:00:00Z"))
                .sourceUrl("https://www.catholic.ac.kr").bodyText("  재학생 대상 신청 안내입니다.  ")
                .attachments(List.of()).extractionStatus(ExtractionStatus.DONE).now(Instant.now())
                .build();
        assertThat(NoticeQueryService.bodyPreviewOf(shortNotice)).isEqualTo("재학생 대상 신청 안내입니다.");

        String longText = "가".repeat(450);
        Notice longNotice = Notice.builder()
                .sourceId(1L).articleNo(3L).title("공지").postedAt(Instant.parse("2026-11-20T15:00:00Z"))
                .sourceUrl("https://www.catholic.ac.kr").bodyText(longText)
                .attachments(List.of()).extractionStatus(ExtractionStatus.DONE).now(Instant.now())
                .build();
        String preview = NoticeQueryService.bodyPreviewOf(longNotice);
        assertThat(preview).hasSize(NoticeQueryService.BODY_PREVIEW_MAX_LENGTH + 1);
        assertThat(preview).endsWith("…");
        assertThat(preview).startsWith("가".repeat(400));

        // 400번째 경계에 이모지(서로게이트 페어)가 걸려도 문자가 깨지지 않는다.
        Notice emojiBoundary = Notice.builder()
                .sourceId(1L).articleNo(4L).title("공지").postedAt(Instant.parse("2026-11-20T15:00:00Z"))
                .sourceUrl("https://www.catholic.ac.kr").bodyText("가".repeat(399) + "📢안내")
                .attachments(List.of()).extractionStatus(ExtractionStatus.DONE).now(Instant.now())
                .build();
        assertThat(NoticeQueryService.bodyPreviewOf(emojiBoundary)).isEqualTo("가".repeat(399) + "…");
    }
}
