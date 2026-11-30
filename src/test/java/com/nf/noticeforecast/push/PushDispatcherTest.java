package com.nf.noticeforecast.push;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.nf.noticeforecast.device.Device;
import com.nf.noticeforecast.device.PushSubscription;
import com.nf.noticeforecast.device.PushSubscriptionRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.json.JsonMapper;

class PushDispatcherTest {

    private final PushSender sender = mock(PushSender.class);
    private final PushSubscriptionRepository subscriptions = mock(PushSubscriptionRepository.class);
    private final PushLogRepository logs = mock(PushLogRepository.class);
    private final PushDispatcher dispatcher = new PushDispatcher(sender, subscriptions, logs,
            JsonMapper.builder().build(), Clock.systemUTC());
    private final PushPayload payload = PushPayload.forNotice(PushType.DEADLINE, "마감 임박", "본문", 1024L);
    private Device device;

    @BeforeEach
    void setUp() {
        device = Device.register("ABCD-EFGH", Instant.now());
        ReflectionTestUtils.setField(device, "id", "device-1");
        PushSubscription subscription = mock(PushSubscription.class);
        when(subscription.getDeviceId()).thenReturn("device-1");
        when(subscriptions.findById("device-1")).thenReturn(Optional.of(subscription));
    }

    @Test
    void 보내면_제목과_본문을_포함해_기록을_남기고_새_공지에만_빠른_동작이_들어간다() {
        when(sender.send(any(), anyString())).thenReturn(new PushSender.Result(PushSender.Outcome.SENT, 201));

        assertThat(dispatcher.dispatch(device, payload, null, 2)).isEqualTo(PushDispatcher.Delivery.SENT);

        ArgumentCaptor<PushLog> captor = ArgumentCaptor.forClass(PushLog.class);
        verify(logs).save(captor.capture());
        assertThat(captor.getValue().getTitle()).isEqualTo("마감 임박");
        assertThat(captor.getValue().getBody()).isEqualTo("본문");
        assertThat(captor.getValue().isSimulated()).isFalse();
        verify(sender).send(any(), org.mockito.ArgumentMatchers.contains("\"actions\":[]"));

        PushPayload newNotice = PushPayload.forNotice(PushType.NEW_NOTICE, "기숙사 입사 신청", "요약", 2048L);
        assertThat(dispatcher.dispatch(device, newNotice, null, 0)).isEqualTo(PushDispatcher.Delivery.SENT);
        verify(sender).send(any(), org.mockito.ArgumentMatchers.contains("\"actions\":[\"PLANNED\",\"DISMISSED\"]"));
    }

    @Test
    void 가상_변경_알림은_simulated_true로_기록한다() {
        when(sender.send(any(), anyString())).thenReturn(new PushSender.Result(PushSender.Outcome.SENT, 201));

        assertThat(dispatcher.dispatch(device, payload, null, 2, true)).isEqualTo(PushDispatcher.Delivery.SENT);

        ArgumentCaptor<PushLog> captor = ArgumentCaptor.forClass(PushLog.class);
        verify(logs).save(captor.capture());
        assertThat(captor.getValue().isSimulated()).isTrue();
    }

    @Test
    void 이미_보낸_알림과_꺼_둔_종류는_보내지_않는다() {
        when(logs.existsByDeviceIdAndTypeAndNoticeIdAndSeriesIdAndRevision(anyString(), anyString(), anyLong(),
                anyLong(), anyInt())).thenReturn(true);
        assertThat(dispatcher.dispatch(device, payload, null, 2)).isEqualTo(PushDispatcher.Delivery.SKIPPED_DUPLICATE);

        device.updateAlerts(true, true, true, false);
        assertThat(dispatcher.dispatch(device, payload, null, 2)).isEqualTo(PushDispatcher.Delivery.SKIPPED_SETTING);
        verify(sender, never()).send(any(), anyString());
    }

    @Test
    void 새_공지는_안내형이면_안내_알림_설정을_신청형이면_새_공지_설정을_본다() {
        when(sender.send(any(), anyString())).thenReturn(new PushSender.Result(PushSender.Outcome.SENT, 201));
        PushPayload newNotice = PushPayload.forNotice(PushType.NEW_NOTICE, "홈페이지 접속 중단", "요약", 2048L);

        device.updateAlerts(true, true, true, true, false, null);
        assertThat(dispatcher.dispatchNewNotice(device, newNotice, true))
                .isEqualTo(PushDispatcher.Delivery.SKIPPED_SETTING);
        assertThat(dispatcher.dispatchNewNotice(device, newNotice, false)).isEqualTo(PushDispatcher.Delivery.SENT);

        device.updateAlerts(false, true, true, true, true, null);
        assertThat(dispatcher.dispatchNewNotice(device, newNotice, false))
                .isEqualTo(PushDispatcher.Delivery.SKIPPED_SETTING);
        assertThat(dispatcher.dispatchNewNotice(device, newNotice, true)).isEqualTo(PushDispatcher.Delivery.SENT);
    }

    @Test
    void 안내_예보_알림_설정을_보내지_않으면_지금_값을_유지한다() {
        assertThat(device.isAlertInfoNotice()).isTrue();
        assertThat(device.isAlertSeriesPosted()).isTrue();
        device.updateAlerts(true, true, true, true, false, false);
        device.updateAlerts(true, true, true, true, null, null);
        assertThat(device.isAlertInfoNotice()).isFalse();
        assertThat(device.isAlertSeriesPosted()).isFalse();
    }

    @Test
    void 알림_설정을_끄면_종류마다_그_푸시를_보내지_않는다() {
        when(sender.send(any(), anyString())).thenReturn(new PushSender.Result(PushSender.Outcome.SENT, 201));
        PushPayload deadline = PushPayload.forNotice(PushType.DEADLINE, "t", "b", 1L);
        PushPayload changed = PushPayload.forNotice(PushType.NOTICE_CHANGED, "t", "b", 1L);
        PushPayload prep = PushPayload.forNotice(PushType.PREP_START, "t", "b", 1L);
        PushPayload newNotice = PushPayload.forNotice(PushType.NEW_NOTICE, "t", "b", 1L);
        PushPayload series = PushPayload.forNotice(PushType.SERIES_POSTED, "t", "b", 1L);

        device.updateAlerts(false, false, false, false, false, false);

        assertThat(dispatcher.dispatch(device, deadline, null, 0)).isEqualTo(PushDispatcher.Delivery.SKIPPED_SETTING);
        assertThat(dispatcher.dispatch(device, changed, null, 1)).isEqualTo(PushDispatcher.Delivery.SKIPPED_SETTING);
        assertThat(dispatcher.dispatch(device, prep, null, 0)).isEqualTo(PushDispatcher.Delivery.SKIPPED_SETTING);
        assertThat(dispatcher.dispatchNewNotice(device, newNotice, false))
                .isEqualTo(PushDispatcher.Delivery.SKIPPED_SETTING);
        assertThat(dispatcher.dispatchNewNotice(device, newNotice, true))
                .isEqualTo(PushDispatcher.Delivery.SKIPPED_SETTING);
        assertThat(dispatcher.dispatch(device, series, 11L, 0)).isEqualTo(PushDispatcher.Delivery.SKIPPED_SETTING);
        verify(sender, never()).send(any(), anyString());
    }

    @Test
    void 구독이_만료되면_지우고_일시_실패는_기록하지_않는다() {
        when(sender.send(any(), anyString())).thenReturn(new PushSender.Result(PushSender.Outcome.GONE, 410));
        assertThat(dispatcher.dispatch(device, payload, null, 1)).isEqualTo(PushDispatcher.Delivery.GONE);
        verify(subscriptions).deleteById("device-1");

        when(sender.send(any(), anyString())).thenReturn(new PushSender.Result(PushSender.Outcome.FAILED, 503));
        assertThat(dispatcher.dispatch(device, payload, null, 3)).isEqualTo(PushDispatcher.Delivery.FAILED);
        verify(logs, org.mockito.Mockito.times(1)).save(any(PushLog.class));
    }
}
