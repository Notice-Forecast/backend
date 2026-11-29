package com.nf.noticeforecast.push;

import com.nf.noticeforecast.device.Device;
import com.nf.noticeforecast.global.time.KoreanTime;
import com.nf.noticeforecast.notice.NoticeRepository;
import com.nf.noticeforecast.notice.NoticeSource;
import com.nf.noticeforecast.notice.NoticeSourceRepository;
import com.nf.noticeforecast.push.dto.NotificationListResponse;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 기기의 최근 7일 알림 내역과 알림량(CLAUDE.md 7장, 11/28·11/29 결정).
 * 테스트 푸시는 push_log에 남기지 않고, 가상 변경 알림(simulated=true)은 조회에서 뺀다.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class NotificationQueryService {

    static final Duration WINDOW = Duration.ofDays(7);

    private final PushLogRepository pushLogRepository;
    private final NoticeRepository noticeRepository;
    private final NoticeSourceRepository noticeSourceRepository;
    private final Clock clock;

    public NotificationListResponse recent(Device device) {
        Instant since = clock.instant().minus(WINDOW);
        List<NotificationListResponse.Item> items = pushLogRepository
                .findAllByDeviceIdAndSimulatedFalseAndSentAtGreaterThanEqualOrderBySentAtDescIdDesc(
                        device.getId(), since)
                .stream()
                .map(NotificationQueryService::toItem)
                .toList();
        List<Long> visibleSourceIds = noticeSourceRepository.findAll().stream()
                .filter(source -> NoticeAlerts.seesSource(device, source))
                .map(NoticeSource::getId)
                .toList();
        long newNoticesLastWeek = visibleSourceIds.isEmpty() ? 0L
                : noticeRepository.countVisiblePostedSince(visibleSourceIds, since);
        return new NotificationListResponse(items.size(), newNoticesLastWeek, items);
    }

    private static NotificationListResponse.Item toItem(PushLog log) {
        return new NotificationListResponse.Item(
                log.getId(),
                PushType.valueOf(log.getType()),
                log.noticeIdOrNull(),
                log.getTitle(),
                log.getBody(),
                KoreanTime.from(log.getSentAt()));
    }
}
