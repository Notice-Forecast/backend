package com.nf.noticeforecast.push;

import com.nf.noticeforecast.device.Device;
import com.nf.noticeforecast.device.DeviceRepository;
import com.nf.noticeforecast.device.PushSubscription;
import com.nf.noticeforecast.device.PushSubscriptionRepository;
import com.nf.noticeforecast.extract.card.Card;
import com.nf.noticeforecast.extract.card.ScheduleItem;
import com.nf.noticeforecast.forecast.FollowNotify;
import com.nf.noticeforecast.forecast.SeriesFollow;
import com.nf.noticeforecast.forecast.SeriesFollowRepository;
import com.nf.noticeforecast.global.time.KoreanTime;
import com.nf.noticeforecast.notice.CardDiff;
import com.nf.noticeforecast.notice.DepartmentNames;
import com.nf.noticeforecast.notice.DisplayTitles;
import com.nf.noticeforecast.notice.MyStatus;
import com.nf.noticeforecast.notice.Notice;
import com.nf.noticeforecast.notice.NoticeAlertRow;
import com.nf.noticeforecast.notice.NoticeRepository;
import com.nf.noticeforecast.notice.NoticeSource;
import com.nf.noticeforecast.notice.NoticeSourceRepository;
import com.nf.noticeforecast.notice.NoticeStatus;
import com.nf.noticeforecast.notice.NoticeStatusRepository;
import com.nf.noticeforecast.notice.NoticeTitleRow;
import com.nf.noticeforecast.notice.SourceKind;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * 공지 알림을 고르고 보낸다(CLAUDE.md 9.2~9.3, 문구는 11/28 결정).
 * <ul>
 *   <li>새 공지: 카드가 저장된 직후. 게시 48시간 이내이고 목록에서 닫히기 전인 공지만(11/28·11/29 결정). 상태가 없고 matchFilter로 불충족이 없는 기기.
 *   안내형은 자격 판정 없이 모두에게 보낸다(11/29 결정).
 *   학과 공지는 주전공·추가 전공이 그 학과인 기기만. 공지당 1회.</li>
 *   <li>공지 변경: 카드가 바뀐 직후(revision 상승). 그 공지가 신청 예정인 기기. 자격이 완화돼 새로 해당하게 된 기기는 새 공지를 그때 받는다.</li>
 *   <li>준비 시작: 매일 09:00. 신청 예정이고 PREP_START가 오늘.</li>
 *   <li>마감 임박: 10분마다. 신청 예정이고 마감이 24시간 안. 날짜만 있는 마감은 마감 전날 00:00부터(11/27 결정).</li>
 * </ul>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class NoticeAlerts {

    static final Duration NEW_NOTICE_WINDOW = Duration.ofHours(48);
    private static final Duration DEADLINE_WINDOW = Duration.ofHours(24);
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("M/d");
    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("M/d HH:mm");
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm");

    private final PushDispatcher dispatcher;
    private final DeviceRepository deviceRepository;
    private final PushSubscriptionRepository subscriptionRepository;
    private final PushLogRepository pushLogRepository;
    private final SeriesFollowRepository seriesFollowRepository;
    private final NoticeRepository noticeRepository;
    private final NoticeSourceRepository sourceRepository;
    private final NoticeStatusRepository statusRepository;
    private final Clock clock;

    /**
     * 카드를 저장한 직후에 부른다. 실패해도 카드 저장에는 영향을 주지 않는다.
     * 자격 조건이 바뀌면 이전 카드로는 해당하지 않았고 새 카드로 해당하게 된 기기에만 게시 48시간 제한 없이
     * 새 공지 알림을 보낸다(CLAUDE.md 9.2). 원래 해당하던 기기는 재추출 때 다시 받지 않는다(12/1 수정).
     */
    public void onCardSaved(Notice notice, List<CardDiff.CardChange> changes, Card previousCard) {
        try {
            if (!changes.isEmpty()) {
                sendChanged(notice);
            }
            boolean conditionsChanged = changes.stream().anyMatch(c -> CardDiff.CONDITIONS.equals(c.field()));
            if (conditionsChanged) {
                if (previousCard != null) {
                    sendNewNotice(notice, true, device -> !ServerEligibility.notExcluded(previousCard, device));
                }
            } else {
                sendNewNotice(notice);
            }
        } catch (RuntimeException e) {
            log.warn("alerts failed for notice {}: {}", notice.getId(), e.toString());
        }
    }

    void sendNewNotice(Notice notice) {
        sendNewNotice(notice, false, device -> true);
    }

    private void sendNewNotice(Notice notice, boolean skipAgeWindow, Predicate<Device> extraFilter) {
        Instant now = clock.instant();
        if (notice.getCard() == null
                || (!skipAgeWindow && notice.getPostedAt().isBefore(now.minus(NEW_NOTICE_WINDOW)))
                || closed(notice, now)) {
            return;
        }
        NoticeSource source = sourceRepository.findById(notice.getSourceId()).orElse(null);
        Set<String> withStatus = statusRepository.findAllByNoticeId(notice.getId()).stream()
                .map(NoticeStatus::getDeviceId).collect(Collectors.toSet());
        PushPayload payload = PushPayload.forNotice(PushType.NEW_NOTICE,
                DisplayTitles.clean(notice.getTitle(), notice.getDepartment()),
                notice.getCard().summary(), notice.getId());
        boolean info = notice.getCard().infoKind();
        int sent = 0;
        for (Device device : subscribedDevices()) {
            if (device.hasMatchFilter() && !withStatus.contains(device.getId()) && seesSource(device, source)
                    && ServerEligibility.notExcluded(notice.getCard(), device)
                    && extraFilter.test(device)
                    && !pushLogRepository.existsByDeviceIdAndTypeAndNoticeId(device.getId(),
                            PushType.SERIES_POSTED.name(), notice.getId())
                    && dispatcher.dispatchNewNotice(device, payload, info) == PushDispatcher.Delivery.SENT) {
                sent++;
            }
        }
        if (sent > 0) {
            log.info("new notice alert {} sent to {} devices", notice.getId(), sent);
        }
    }

    /**
     * 예보 계열에 새 공지가 연결됐을 때 notify=IMMEDIATE 구독 기기에 보낸다(CLAUDE.md 9.2~9.3, 16.5).
     * 게시 48시간 이내 공지만 대상이며, 자격 여부와 무관하게 보낸다. 같은 공지로 NEW_NOTICE를 이미 받았으면 건너뛴다.
     */
    public void sendSeriesPosted(NoticeTitleRow row, Long seriesId) {
        if (row == null || seriesId == null) {
            return;
        }
        Instant now = clock.instant();
        if (row.postedAt().isBefore(now.minus(NEW_NOTICE_WINDOW))) {
            return;
        }
        List<SeriesFollow> followers = seriesFollowRepository.findAllBySeriesIdAndNotify(
                seriesId, FollowNotify.IMMEDIATE.name());
        if (followers.isEmpty()) {
            return;
        }
        List<String> deviceIds = followers.stream().map(SeriesFollow::getDeviceId).distinct().toList();
        PushPayload payload = PushPayload.forNotice(
                PushType.SERIES_POSTED,
                "기다리던 공지가 올라왔어요",
                DisplayTitles.clean(row.title(), row.department()),
                row.id());
        int sent = 0;
        for (Device device : deviceRepository.findAllById(deviceIds)) {
            if (!pushLogRepository.existsByDeviceIdAndTypeAndNoticeId(device.getId(),
                    PushType.NEW_NOTICE.name(), row.id())
                    && dispatcher.dispatch(device, payload, seriesId, 0) == PushDispatcher.Delivery.SENT) {
                sent++;
            }
        }
        if (sent > 0) {
            log.info("series posted alert (series={}, notice={}) sent to {} devices", seriesId, row.id(), sent);
        }
    }

    public void sendChanged(Notice notice) {
        String title = DisplayTitles.clean(notice.getTitle(), notice.getDepartment());
        PushPayload payload = PushPayload.forNotice(PushType.NOTICE_CHANGED, title, changedBody(notice), notice.getId());
        for (Device device : plannedDevices(notice.getId())) {
            dispatcher.dispatch(device, payload, null, notice.getRevision(), notice.isSimulated());
        }
    }

    public void sendPrepStarts() {
        LocalDate today = LocalDate.ofInstant(clock.instant(), KoreanTime.ZONE);
        for (Map.Entry<NoticeAlertRow, List<Device>> entry : plannedByNotice().entrySet()) {
            NoticeAlertRow notice = entry.getKey();
            if (!prepStartsOn(notice.card(), today)) {
                continue;
            }
            PushPayload payload = PushPayload.forNotice(PushType.PREP_START, notice.displayTitle(),
                    prepStartBody(notice), notice.id());
            entry.getValue().forEach(device -> dispatcher.dispatch(device, payload, null, 0));
        }
    }

    public void sendDeadlines() {
        Instant now = clock.instant();
        for (Map.Entry<NoticeAlertRow, List<Device>> entry : plannedByNotice().entrySet()) {
            NoticeAlertRow notice = entry.getKey();
            if (!deadlineSoon(notice.deadlineAt(), notice.deadlineAllDay(), now)) {
                continue;
            }
            PushPayload payload = PushPayload.forNotice(PushType.DEADLINE, notice.displayTitle(),
                    deadlineBody(notice, now), notice.id());
            entry.getValue().forEach(device -> dispatcher.dispatch(device, payload, null, 0));
        }
    }

    /** 테스트 푸시(POST /internal/push/test)도 실제 알림과 같은 제목·본문·빠른 동작 형식으로 만든다. */
    public PushPayload previewPayload(PushType type, Notice notice) {
        String displayTitle = DisplayTitles.clean(notice.getTitle(), notice.getDepartment());
        NoticeAlertRow row = new NoticeAlertRow(notice.getId(), notice.getTitle(), notice.getDepartment(),
                notice.getDeadlineAt(), notice.isDeadlineAllDay(), notice.getRevision(), notice.getCard());
        return switch (type) {
            case NEW_NOTICE -> PushPayload.forNotice(PushType.NEW_NOTICE, displayTitle,
                    notice.getCard() != null && notice.getCard().summary() != null
                            ? notice.getCard().summary() : "새 공지가 올라왔어요.",
                    notice.getId());
            case SERIES_POSTED -> PushPayload.forNotice(PushType.SERIES_POSTED, "기다리던 공지가 올라왔어요",
                    displayTitle, notice.getId());
            case NOTICE_CHANGED -> PushPayload.forNotice(PushType.NOTICE_CHANGED, displayTitle,
                    changedBody(notice), notice.getId());
            case PREP_START -> PushPayload.forNotice(PushType.PREP_START, displayTitle,
                    prepStartBody(row), notice.getId());
            case DEADLINE -> PushPayload.forNotice(PushType.DEADLINE, displayTitle,
                    notice.getDeadlineAt() != null ? deadlineBody(row, clock.instant())
                            : "오늘 18:00 마감이에요",
                    notice.getId());
        };
    }

    static String changedBody(Notice notice) {
        String summary = notice.getChangeSummary();
        return summary == null || summary.isBlank() ? "공지 내용이 바뀌었어요." : summary;
    }

    static String prepStartBody(NoticeAlertRow notice) {
        String deadline = deadlineText(notice);
        return deadline == null ? "오늘부터 준비하세요." : "오늘부터 준비하세요 · 마감 " + deadline;
    }

    /** 마감이 24시간 안. 날짜만 있는 마감은 마감 전날 00:00부터 그날이 끝날 때까지. */
    static boolean deadlineSoon(Instant deadline, boolean allDay, Instant now) {
        if (deadline == null) {
            return false;
        }
        if (allDay) {
            return !now.isBefore(deadline.minus(Duration.ofDays(1))) && now.isBefore(deadline.plus(Duration.ofDays(1)));
        }
        return now.isBefore(deadline) && !deadline.isAfter(now.plus(DEADLINE_WINDOW));
    }

    /** 목록에서 닫혔는지(CLAUDE.md 16.2). 신청형은 마감, 안내형은 마지막 일정 또는 게시 7일 */
    static boolean closed(Notice notice, Instant now) {
        return notice.getClosesAt() != null && !now.isBefore(notice.getClosesAt());
    }

    static boolean deadlinePassed(Notice notice, Instant now) {
        Instant deadline = notice.getDeadlineAt();
        if (deadline == null) {
            return false;
        }
        return notice.isDeadlineAllDay() ? !now.isBefore(deadline.plus(Duration.ofDays(1))) : !now.isBefore(deadline);
    }

    /** 예: "오늘 18:00 마감이에요", 날짜만 있으면 "내일까지예요" */
    static String deadlineBody(NoticeAlertRow notice, Instant now) {
        LocalDate today = LocalDate.ofInstant(now, KoreanTime.ZONE);
        var deadline = notice.deadlineAt().atZone(KoreanTime.ZONE);
        String day = deadline.toLocalDate().equals(today) ? "오늘" : "내일";
        return notice.deadlineAllDay()
                ? day + "까지예요"
                : day + " " + deadline.format(TIME) + " 마감이에요";
    }

    static boolean prepStartsOn(Card card, LocalDate day) {
        if (card == null) {
            return false;
        }
        return card.schedule().stream()
                .filter(item -> "PREP_START".equals(item.type()))
                .map(ScheduleItem::at)
                .anyMatch(at -> at != null && at.startsWith(day.toString()));
    }

    private static String deadlineText(NoticeAlertRow notice) {
        if (notice.deadlineAt() == null) {
            return null;
        }
        var deadline = notice.deadlineAt().atZone(KoreanTime.ZONE);
        return notice.deadlineAllDay() ? deadline.format(DATE) : deadline.format(DATE_TIME);
    }

    /** 본교 공지는 모두, 학과 공지는 주전공·추가 전공이 그 학과인 기기만(CLAUDE.md 9.3). */
    public static boolean seesSource(Device device, NoticeSource source) {
        if (source == null || source.getKind() == SourceKind.UNIVERSITY) {
            return true;
        }
        String site = DepartmentNames.normalize(source.getName());
        return site.equals(DepartmentNames.normalize(device.getMatchDepartment()))
                || device.getMatchExtraDepartments().stream().anyMatch(name -> site.equals(DepartmentNames.normalize(name)));
    }

    private List<Device> subscribedDevices() {
        List<String> ids = subscriptionRepository.findAll().stream().map(PushSubscription::getDeviceId).toList();
        return deviceRepository.findAllById(ids);
    }

    private List<Device> plannedDevices(Long noticeId) {
        List<String> ids = statusRepository.findAllByNoticeIdAndStatus(noticeId, MyStatus.PLANNED.name()).stream()
                .map(NoticeStatus::getDeviceId).toList();
        return deviceRepository.findAllById(ids);
    }

    private Map<NoticeAlertRow, List<Device>> plannedByNotice() {
        List<NoticeStatus> planned = statusRepository.findAllByStatus(MyStatus.PLANNED.name());
        if (planned.isEmpty()) {
            return Map.of();
        }
        Map<String, Device> devices = deviceRepository.findAllById(
                        planned.stream().map(NoticeStatus::getDeviceId).distinct().toList()).stream()
                .collect(Collectors.toMap(Device::getId, Function.identity()));
        Map<Long, NoticeAlertRow> notices = noticeRepository.findAlertRows(
                        planned.stream().map(NoticeStatus::getNoticeId).distinct().toList()).stream()
                .collect(Collectors.toMap(NoticeAlertRow::id, Function.identity()));
        return planned.stream()
                .filter(s -> devices.containsKey(s.getDeviceId()) && notices.containsKey(s.getNoticeId()))
                .collect(Collectors.groupingBy(s -> notices.get(s.getNoticeId()),
                        Collectors.mapping(s -> devices.get(s.getDeviceId()), Collectors.toList())));
    }
}
