package com.nf.noticeforecast.push;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.nf.noticeforecast.device.Device;
import com.nf.noticeforecast.device.DeviceRepository;
import com.nf.noticeforecast.device.EnrollmentStatus;
import com.nf.noticeforecast.device.PushSubscription;
import com.nf.noticeforecast.device.PushSubscriptionRepository;
import com.nf.noticeforecast.extract.card.Card;
import com.nf.noticeforecast.extract.card.CardCondition;
import com.nf.noticeforecast.extract.card.ScheduleItem;
import com.nf.noticeforecast.forecast.FollowNotify;
import com.nf.noticeforecast.forecast.FollowSource;
import com.nf.noticeforecast.forecast.SeriesFollow;
import com.nf.noticeforecast.forecast.SeriesFollowRepository;
import com.nf.noticeforecast.notice.ExtractionStatus;
import com.nf.noticeforecast.notice.Notice;
import com.nf.noticeforecast.notice.NoticeAlertRow;
import com.nf.noticeforecast.notice.NoticeRepository;
import com.nf.noticeforecast.notice.NoticeSource;
import com.nf.noticeforecast.notice.NoticeSourceRepository;
import com.nf.noticeforecast.notice.NoticeStatusRepository;
import com.nf.noticeforecast.notice.NoticeTitleRow;
import com.nf.noticeforecast.notice.SourceKind;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

class NoticeAlertsTest {

    private static final Instant NOW = Instant.parse("2026-11-28T03:00:00Z"); // 11/28 12:00 KST

    private static Notice notice(Instant posted, Instant deadline, boolean allDay, Card card) {
        Notice notice = Notice.builder().sourceId(1L).articleNo(1L).title("계절학기 수강신청").postedAt(posted)
                .sourceUrl("https://www.catholic.ac.kr").attachments(List.of()).deadlineAt(deadline)
                .extractionStatus(ExtractionStatus.DONE).now(posted).build();
        ReflectionTestUtils.setField(notice, "id", 10L);
        ReflectionTestUtils.setField(notice, "deadlineAllDay", allDay);
        ReflectionTestUtils.setField(notice, "card", card);
        return notice;
    }

    private static Card card(CardCondition... conditions) {
        return new Card("겨울 계절학기 수강신청 안내", true, List.of(conditions),
                List.of(new ScheduleItem("PREP_START", "준비", "2026-11-28", true, "RULE")), List.of(), null);
    }

    @Test
    void 마감_임박은_24시간_안이고_날짜만_있으면_전날부터_그날까지다() {
        assertThat(NoticeAlerts.deadlineSoon(NOW.plusSeconds(3_600 * 23), false, NOW)).isTrue();
        assertThat(NoticeAlerts.deadlineSoon(NOW.plusSeconds(3_600 * 25), false, NOW)).isFalse();
        assertThat(NoticeAlerts.deadlineSoon(NOW.minusSeconds(60), false, NOW)).isFalse();
        Instant nov29 = Instant.parse("2026-11-28T15:00:00Z"); // 11/29 00:00 KST
        assertThat(NoticeAlerts.deadlineSoon(nov29, true, NOW)).isTrue();
        Instant nov30 = Instant.parse("2026-11-29T15:00:00Z");
        assertThat(NoticeAlerts.deadlineSoon(nov30, true, NOW)).isFalse();
    }

    @Test
    void 마감_임박과_준비_시작과_공지_변경_문구는_제목이_공지명이고_본문에_핵심_내용을_넣는다() {
        assertThat(NoticeAlerts.deadlineBody(new NoticeAlertRow(10L, "계절학기 수강신청", null,
                Instant.parse("2026-11-28T09:00:00Z"), false, 1, null), NOW)).isEqualTo("오늘 18:00 마감이에요");
        assertThat(NoticeAlerts.deadlineBody(new NoticeAlertRow(10L, "계절학기 수강신청", null,
                Instant.parse("2026-11-28T15:00:00Z"), true, 1, null), NOW)).isEqualTo("내일까지예요");
        assertThat(NoticeAlerts.prepStartBody(new NoticeAlertRow(10L, "[학사지원팀] 계절학기 수강신청", "학사지원팀",
                Instant.parse("2026-11-28T09:00:00Z"), false, 1, null)))
                .isEqualTo("오늘부터 준비하세요 · 마감 11/28 18:00");
        assertThat(NoticeAlerts.prepStartBody(new NoticeAlertRow(10L, "계절학기 수강신청", null, null, false, 1, null)))
                .isEqualTo("오늘부터 준비하세요.");

        Notice changed = notice(NOW, null, false, card());
        ReflectionTestUtils.setField(changed, "changeSummary", "신청 마감이 11/16에서 11/18로 바뀌었어요.");
        assertThat(NoticeAlerts.changedBody(changed)).isEqualTo("신청 마감이 11/16에서 11/18로 바뀌었어요.");
    }

    @Test
    void 준비_시작일이_오늘인지_본다() {
        assertThat(NoticeAlerts.prepStartsOn(card(), LocalDate.of(2026, 11, 28))).isTrue();
        assertThat(NoticeAlerts.prepStartsOn(card(), LocalDate.of(2026, 11, 29))).isFalse();
    }

    @Test
    void 새_공지는_48시간_이내이고_matchFilter가_맞고_상태가_없는_기기에만_보낸다() {
        PushDispatcher dispatcher = mock(PushDispatcher.class);
        DeviceRepository devices = mock(DeviceRepository.class);
        PushSubscriptionRepository subscriptions = mock(PushSubscriptionRepository.class);
        NoticeSourceRepository sources = mock(NoticeSourceRepository.class);
        NoticeStatusRepository statuses = mock(NoticeStatusRepository.class);
        NoticeAlerts alerts = new NoticeAlerts(dispatcher, devices, subscriptions, mock(PushLogRepository.class),
                mock(SeriesFollowRepository.class), mock(NoticeRepository.class), sources,
                statuses, Clock.fixed(NOW, ZoneOffset.UTC));

        Device match = Device.register("AAAA-AAAA", NOW);
        ReflectionTestUtils.setField(match, "id", "match");
        match.updateMatchFilter("컴퓨터정보공학부", List.of(), 3, EnrollmentStatus.ENROLLED);
        Device other = Device.register("BBBB-BBBB", NOW);
        ReflectionTestUtils.setField(other, "id", "other");
        other.updateMatchFilter("경영학과", List.of(), 3, EnrollmentStatus.ENROLLED);
        Device noFilter = Device.register("CCCC-CCCC", NOW);
        ReflectionTestUtils.setField(noFilter, "id", "none");
        PushSubscription subscription = mock(PushSubscription.class);
        when(subscription.getDeviceId()).thenReturn("match");
        when(subscriptions.findAll()).thenReturn(List.of(subscription));
        when(devices.findAllById(any())).thenReturn(List.of(match, other, noFilter));
        when(sources.findById(1L)).thenReturn(Optional.of(NoticeSource.of("가톨릭대학교", "https://www.catholic.ac.kr",
                "/ko/campuslife/notice.do", SourceKind.UNIVERSITY)));
        when(statuses.findAllByNoticeId(10L)).thenReturn(List.of());
        when(dispatcher.dispatchNewNotice(any(), any(), anyBoolean())).thenReturn(PushDispatcher.Delivery.SENT);

        Card csieOnly = card(new CardCondition("DEPARTMENT", "IN", List.of("컴퓨터정보공학부"), "근거", "본문"));
        alerts.sendNewNotice(notice(NOW.minusSeconds(3_600), null, false, csieOnly));
        verify(dispatcher).dispatchNewNotice(eq(match), any(), eq(false));
        verify(dispatcher, never()).dispatchNewNotice(eq(other), any(), anyBoolean());
        verify(dispatcher, never()).dispatchNewNotice(eq(noFilter), any(), anyBoolean());

        alerts.sendNewNotice(notice(NOW.minusSeconds(3_600 * 49), null, false, csieOnly));
        verify(dispatcher, org.mockito.Mockito.times(1)).dispatchNewNotice(eq(match), any(), anyBoolean());

        Card info = new Card("홈페이지 접속 중단 안내", true, List.of(), List.of(), List.of(), null,
                "INFO", "GENERAL", null);
        alerts.sendNewNotice(notice(NOW.minusSeconds(3_600), null, false, info));
        verify(dispatcher).dispatchNewNotice(eq(match), any(), eq(true));
    }

    @Test
    void 게시_3일_지난_공지도_자격_조건이_바뀌면_마감_전에는_새로_해당한_기기에만_새_공지를_보낸다() {
        PushDispatcher dispatcher = mock(PushDispatcher.class);
        DeviceRepository devices = mock(DeviceRepository.class);
        PushSubscriptionRepository subscriptions = mock(PushSubscriptionRepository.class);
        NoticeSourceRepository sources = mock(NoticeSourceRepository.class);
        NoticeStatusRepository statuses = mock(NoticeStatusRepository.class);
        NoticeAlerts alerts = new NoticeAlerts(dispatcher, devices, subscriptions, mock(PushLogRepository.class),
                mock(SeriesFollowRepository.class), mock(NoticeRepository.class), sources,
                statuses, Clock.fixed(NOW, ZoneOffset.UTC));

        Device match = Device.register("AAAA-AAAA", NOW);
        ReflectionTestUtils.setField(match, "id", "match");
        match.updateMatchFilter("컴퓨터정보공학부", List.of(), 3, EnrollmentStatus.ENROLLED);
        PushSubscription subscription = mock(PushSubscription.class);
        when(subscription.getDeviceId()).thenReturn("match");
        when(subscriptions.findAll()).thenReturn(List.of(subscription));
        when(devices.findAllById(List.of("match"))).thenReturn(List.of(match));
        when(sources.findById(1L)).thenReturn(Optional.of(NoticeSource.of("가톨릭대학교", "https://www.catholic.ac.kr",
                "/ko/campuslife/notice.do", SourceKind.UNIVERSITY)));
        when(statuses.findAllByNoticeId(10L)).thenReturn(List.of());
        when(statuses.findAllByNoticeIdAndStatus(10L, "PLANNED")).thenReturn(List.of());
        when(dispatcher.dispatchNewNotice(any(), any(), anyBoolean())).thenReturn(PushDispatcher.Delivery.SENT);

        List<com.nf.noticeforecast.notice.CardDiff.CardChange> condChange = List.of(
                new com.nf.noticeforecast.notice.CardDiff.CardChange("CONDITIONS", "old", "new"));
        Card bizOnly = card(new CardCondition("DEPARTMENT", "IN", List.of("경영학과"), "근거", "본문"));
        Card enrolledOnly = card(new CardCondition("ENROLLMENT_STATUS", "IN", List.of("ENROLLED"), "근거", "본문"));

        Notice openOld = notice(NOW.minusSeconds(86_400L * 3), NOW.plusSeconds(86_400L), false, card());
        alerts.onCardSaved(openOld, condChange, bizOnly);
        verify(dispatcher, org.mockito.Mockito.times(1)).dispatchNewNotice(eq(match), any(), anyBoolean());

        // 이전 카드로도 해당하던 기기는 다시 받지 않는다(재추출로 조건이 다르게 정리된 경우)
        alerts.onCardSaved(openOld, condChange, enrolledOnly);
        verify(dispatcher, org.mockito.Mockito.times(1)).dispatchNewNotice(eq(match), any(), anyBoolean());

        Notice closedOld = notice(NOW.minusSeconds(86_400L * 3), NOW.minusSeconds(3_600), false, card());
        alerts.onCardSaved(closedOld, condChange, bizOnly);
        verify(dispatcher, org.mockito.Mockito.times(1)).dispatchNewNotice(eq(match), any(), anyBoolean());
    }

    @Test
    void 마감_임박과_준비_시작은_revision과_무관하게_0으로_발송한다() {
        PushDispatcher dispatcher = mock(PushDispatcher.class);
        DeviceRepository devices = mock(DeviceRepository.class);
        NoticeRepository notices = mock(NoticeRepository.class);
        NoticeStatusRepository statuses = mock(NoticeStatusRepository.class);
        NoticeAlerts alerts = new NoticeAlerts(dispatcher, devices, mock(PushSubscriptionRepository.class),
                mock(PushLogRepository.class), mock(SeriesFollowRepository.class), notices,
                mock(NoticeSourceRepository.class), statuses, Clock.fixed(NOW, ZoneOffset.UTC));

        Device device = Device.register("AAAA-AAAA", NOW);
        ReflectionTestUtils.setField(device, "id", "d1");
        com.nf.noticeforecast.notice.NoticeStatus status = mock(com.nf.noticeforecast.notice.NoticeStatus.class);
        when(status.getDeviceId()).thenReturn("d1");
        when(status.getNoticeId()).thenReturn(10L);
        when(statuses.findAllByStatus("PLANNED")).thenReturn(List.of(status));
        when(devices.findAllById(any())).thenReturn(List.of(device));
        when(notices.findAlertRows(any())).thenReturn(List.of(
                new NoticeAlertRow(10L, "계절학기 수강신청", null, NOW.plusSeconds(3_600), false, 3, card())));

        alerts.sendDeadlines();
        alerts.sendPrepStarts();

        verify(dispatcher, org.mockito.Mockito.times(2)).dispatch(eq(device), any(), isNull(), eq(0));
    }

    @Test
    void 예보_계열_게시_알림은_IMMEDIATE_구독자에게_보내고_새_공지_알림과_겹치면_건너뛴다() {
        PushDispatcher dispatcher = mock(PushDispatcher.class);
        DeviceRepository devices = mock(DeviceRepository.class);
        PushLogRepository pushLogs = mock(PushLogRepository.class);
        SeriesFollowRepository follows = mock(SeriesFollowRepository.class);
        NoticeAlerts alerts = new NoticeAlerts(dispatcher, devices, mock(PushSubscriptionRepository.class),
                pushLogs, follows, mock(NoticeRepository.class), mock(NoticeSourceRepository.class),
                mock(NoticeStatusRepository.class), Clock.fixed(NOW, ZoneOffset.UTC));

        Device fresh = Device.register("AAAA-AAAA", NOW);
        ReflectionTestUtils.setField(fresh, "id", "d1");
        Device alreadyNotified = Device.register("BBBB-BBBB", NOW);
        ReflectionTestUtils.setField(alreadyNotified, "id", "d2");
        when(follows.findAllBySeriesIdAndNotify(11L, "IMMEDIATE")).thenReturn(List.of(
                SeriesFollow.of("d1", 11L, FollowNotify.IMMEDIATE, FollowSource.MANUAL, NOW),
                SeriesFollow.of("d2", 11L, FollowNotify.IMMEDIATE, FollowSource.RECOMMENDED, NOW)));
        when(devices.findAllById(List.of("d1", "d2"))).thenReturn(List.of(fresh, alreadyNotified));
        when(pushLogs.existsByDeviceIdAndTypeAndNoticeId("d1", "NEW_NOTICE", 50L)).thenReturn(false);
        when(pushLogs.existsByDeviceIdAndTypeAndNoticeId("d2", "NEW_NOTICE", 50L)).thenReturn(true);
        when(dispatcher.dispatch(any(), any(), any(), anyInt())).thenReturn(PushDispatcher.Delivery.SENT);

        NoticeTitleRow row = new NoticeTitleRow(50L, 11L, "[학사지원팀] 2026-2 복수전공 변경 신청", "학사지원팀",
                "ACADEMIC", NOW.minusSeconds(3_600));
        alerts.sendSeriesPosted(row, 11L);

        var payloadCaptor = org.mockito.ArgumentCaptor.forClass(PushPayload.class);
        verify(dispatcher).dispatch(eq(fresh), payloadCaptor.capture(), eq(11L), eq(0));
        assertThat(payloadCaptor.getValue().type()).isEqualTo(PushType.SERIES_POSTED);
        assertThat(payloadCaptor.getValue().title()).isEqualTo("기다리던 공지가 올라왔어요");
        assertThat(payloadCaptor.getValue().body()).isEqualTo("2026-2 복수전공 변경 신청");
        verify(dispatcher, never()).dispatch(eq(alreadyNotified), any(), any(), anyInt());

        // 48시간 지난 과거 공지 연결은 보내지 않는다.
        NoticeTitleRow oldRow = new NoticeTitleRow(51L, 11L, "2025-1 복수전공 변경 신청", "학사지원팀",
                "ACADEMIC", NOW.minusSeconds(3_600 * 49));
        alerts.sendSeriesPosted(oldRow, 11L);
        verify(dispatcher, org.mockito.Mockito.times(1)).dispatch(any(), any(), any(), anyInt());
    }
}
