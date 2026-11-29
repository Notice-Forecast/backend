package com.nf.noticeforecast.internal;

import com.nf.noticeforecast.extract.CardExtractor;
import com.nf.noticeforecast.extract.PrepSchedule;
import com.nf.noticeforecast.extract.card.Card;
import com.nf.noticeforecast.extract.card.ScheduleItem;
import com.nf.noticeforecast.global.error.BusinessException;
import com.nf.noticeforecast.global.error.ErrorCode;
import com.nf.noticeforecast.global.error.InvalidFieldException;
import com.nf.noticeforecast.global.time.KoreanTime;
import com.nf.noticeforecast.internal.dto.SimulateChangeRequest;
import com.nf.noticeforecast.internal.dto.SimulateChangeResponse;
import com.nf.noticeforecast.notice.CardDiff;
import com.nf.noticeforecast.notice.Notice;
import com.nf.noticeforecast.notice.NoticeChange;
import com.nf.noticeforecast.notice.NoticeChangeRepository;
import com.nf.noticeforecast.notice.NoticeRepository;
import com.nf.noticeforecast.push.NoticeAlerts;
import com.nf.noticeforecast.push.PushLogRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 시연용 가상 변경과 되돌리기(CLAUDE.md 9.4, 11/28 결정).
 * 일정 날짜(APPLY_START·APPLY_END·DOCUMENT·EVENT)만 바꿀 수 있고, 실제 변경과 같은 경로로
 * revision·changes·changeSummary·공지 변경 푸시를 태운다.
 */
@Service
@RequiredArgsConstructor
public class SimulateChangeService {

    private static final Map<String, String> ALLOWED_FIELDS = Map.of(
            "APPLY_START", "신청 시작",
            "APPLY_END", "신청 마감",
            "DOCUMENT", "서류 제출",
            "EVENT", "일정");

    private final NoticeRepository noticeRepository;
    private final NoticeChangeRepository noticeChangeRepository;
    private final PushLogRepository pushLogRepository;
    private final PrepSchedule prepSchedule;
    private final NoticeAlerts noticeAlerts;
    private final TransactionTemplate transactionTemplate;
    private final Clock clock;

    private record ParsedAfter(String at, boolean allDay) {
    }

    private record Simulated(Notice notice, List<CardDiff.CardChange> changes) {
    }

    public SimulateChangeResponse simulate(Long noticeId, SimulateChangeRequest request) {
        if (request == null) {
            throw new InvalidFieldException("field", "APPLY_START, APPLY_END, DOCUMENT, EVENT 중 하나여야 합니다.");
        }
        String field = request.field() == null ? "" : request.field().strip();
        if (!ALLOWED_FIELDS.containsKey(field)) {
            throw new InvalidFieldException("field", "APPLY_START, APPLY_END, DOCUMENT, EVENT 중 하나여야 합니다.");
        }
        ParsedAfter parsed = parseAfter(request.after());
        Instant now = clock.instant();

        Simulated simulated = transactionTemplate.execute(status -> {
            Notice notice = noticeRepository.findById(noticeId)
                    .orElseThrow(() -> new BusinessException(ErrorCode.NOTICE_NOT_FOUND));
            if (notice.getCard() == null) {
                throw new BusinessException(ErrorCode.SIMULATION_NOT_ALLOWED);
            }
            Card updated = withSimulatedSchedule(notice.getCard(), field, parsed);
            LocalDate postedDate = LocalDate.ofInstant(notice.getPostedAt(), KoreanTime.ZONE);
            Card scheduled = prepSchedule.apply(updated, postedDate);
            CardExtractor.Deadline deadline = CardExtractor.deadlineOf(scheduled);
            List<CardDiff.CardChange> changes = notice.applySimulatedCard(
                    scheduled,
                    deadline == null ? null : deadline.at(),
                    deadline != null && deadline.allDay(),
                    now);
            noticeRepository.save(notice);
            if (!changes.isEmpty()) {
                noticeChangeRepository.saveAll(changes.stream()
                        .map(change -> NoticeChange.of(notice.getId(), notice.getRevision(), change, true, now))
                        .toList());
            }
            return new Simulated(notice, changes);
        });

        if (simulated != null && !simulated.changes().isEmpty()) {
            noticeAlerts.sendChanged(simulated.notice());
        }
        Notice saved = simulated.notice();
        return new SimulateChangeResponse(saved.getId(), saved.getRevision(), saved.isSimulated(),
                saved.getChangeSummary());
    }

    public SimulateChangeResponse revert(Long noticeId) {
        Instant now = clock.instant();
        Notice saved = transactionTemplate.execute(status -> {
            Notice notice = noticeRepository.findById(noticeId)
                    .orElseThrow(() -> new BusinessException(ErrorCode.NOTICE_NOT_FOUND));
            if (notice.revertSimulation(now)) {
                noticeRepository.save(notice);
                noticeChangeRepository.deleteAllByNoticeIdAndSimulatedTrue(noticeId);
                pushLogRepository.deleteAllByNoticeIdAndSimulatedTrue(noticeId);
            }
            return notice;
        });
        return new SimulateChangeResponse(saved.getId(), saved.getRevision(), saved.isSimulated(),
                saved.getChangeSummary());
    }

    private static Card withSimulatedSchedule(Card card, String field, ParsedAfter parsed) {
        List<ScheduleItem> schedule = new ArrayList<>();
        boolean replaced = false;
        for (ScheduleItem item : card.schedule()) {
            if (!replaced && item != null && field.equals(item.type())) {
                String label = item.label() == null || item.label().isBlank() ? ALLOWED_FIELDS.get(field) : item.label();
                schedule.add(new ScheduleItem(field, label, parsed.at(), parsed.allDay(), "NOTICE"));
                replaced = true;
            } else {
                schedule.add(item);
            }
        }
        if (!replaced) {
            schedule.add(new ScheduleItem(field, ALLOWED_FIELDS.get(field), parsed.at(), parsed.allDay(), "NOTICE"));
        }
        return card.withSchedule(schedule);
    }

    static ParsedAfter parseAfter(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new InvalidFieldException("after", "YYYY-MM-DD 또는 YYYY-MM-DDTHH:mm:ss+09:00 형식이어야 합니다.");
        }
        String value = raw.strip();
        if (value.length() == 10) {
            try {
                return new ParsedAfter(LocalDate.parse(value).toString(), true);
            } catch (DateTimeParseException e) {
                throw new InvalidFieldException("after", "YYYY-MM-DD 또는 YYYY-MM-DDTHH:mm:ss+09:00 형식이어야 합니다.");
            }
        }
        try {
            OffsetDateTime odt = OffsetDateTime.parse(value);
            return new ParsedAfter(DateTimeFormatter.ISO_OFFSET_DATE_TIME.format(KoreanTime.from(odt.toInstant())),
                    false);
        } catch (DateTimeParseException e) {
            throw new InvalidFieldException("after", "YYYY-MM-DD 또는 YYYY-MM-DDTHH:mm:ss+09:00 형식이어야 합니다.");
        }
    }
}
