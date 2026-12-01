package com.nf.noticeforecast.extract;

import com.nf.noticeforecast.attachment.AttachmentCollector;
import com.nf.noticeforecast.attachment.AttachmentText;
import com.nf.noticeforecast.crawl.RobotsPolicy;
import com.nf.noticeforecast.extract.card.Card;
import com.nf.noticeforecast.global.error.BusinessException;
import com.nf.noticeforecast.global.error.ErrorCode;
import com.nf.noticeforecast.global.error.InvalidFieldException;
import com.nf.noticeforecast.global.time.KoreanTime;
import com.nf.noticeforecast.internal.dto.BulkReExtractRequest;
import com.nf.noticeforecast.notice.CardDiff;
import com.nf.noticeforecast.notice.DepartmentDirectory;
import com.nf.noticeforecast.notice.ExtractionReason;
import com.nf.noticeforecast.notice.ExtractionStatus;
import com.nf.noticeforecast.notice.Notice;
import com.nf.noticeforecast.notice.NoticeCardRow;
import com.nf.noticeforecast.notice.NoticeChange;
import com.nf.noticeforecast.notice.NoticeChangeRepository;
import com.nf.noticeforecast.notice.NoticeRepository;
import com.nf.noticeforecast.push.NoticeAlerts;
import com.nf.noticeforecast.push.PushLogRepository;
import jakarta.annotation.PreDestroy;
import java.time.Instant;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

@Slf4j
@Service
@RequiredArgsConstructor
public class ExtractionService {

    private static final int LOCK_STRIPES = 64;
    /** 공지 하나의 400은 건너뛰되, 연속으로 이만큼 거절되면 우리 요청 문제로 보고 배치를 멈춘다. */
    static final int MAX_CONSECUTIVE_REJECTED = 3;

    private final NoticeRepository noticeRepository;
    private final NoticeChangeRepository noticeChangeRepository;
    private final PushLogRepository pushLogRepository;
    private final NoticeAlerts noticeAlerts;
    private final CardExtractor extractor;
    private final AttachmentCollector attachmentCollector;
    private final LlmProperties llmProperties;
    private final TransactionTemplate transactionTemplate;
    private final ExtractionWindow extractionWindow;
    private final DepartmentDirectory departmentDirectory;

    private final AtomicBoolean batchRunning = new AtomicBoolean(false);
    private final ExecutorService background = Executors.newSingleThreadExecutor(r -> {
        Thread thread = new Thread(r, "re-extraction");
        thread.setDaemon(true);
        return thread;
    });
    private final ReentrantLock[] noticeLocks = createLocks();

    public record BatchReport(int extracted, int needsOriginal, int retryLater) {
    }

    public record ReExtractStart(boolean started, boolean running, int candidates, Instant startedAt) {
    }

    private record SavedCard(Notice notice, List<CardDiff.CardChange> changes, Card previousCard) {
    }

    private static ReentrantLock[] createLocks() {
        ReentrantLock[] locks = new ReentrantLock[LOCK_STRIPES];
        for (int i = 0; i < LOCK_STRIPES; i++) {
            locks[i] = new ReentrantLock();
        }
        return locks;
    }

    private ReentrantLock lockFor(Long noticeId) {
        return noticeLocks[Math.floorMod(Long.hashCode(noticeId), LOCK_STRIPES)];
    }

    /** 이번 학기 개시일 45일 전부터 게시된 글(ExtractionWindow) 중 아직 추출하지 않은 공지를 카드로 바꾼다. 호출이 실패한 공지는 PENDING으로 남아 다음 배치에서 다시 시도한다. */
    public BatchReport extractPending() {
        if (!llmProperties.configured()) {
            log.warn("LLM api key is not set; skip extraction");
            return new BatchReport(0, 0, 0);
        }
        return runBatch("extraction", () -> noticeRepository.findExtractionCandidateIds(
                extractionWindow.since(Instant.now())), false, false);
    }

    /**
     * 예전 형식 카드(본문 없음), 지정한 공지(noticeIds), 또는 추출 범위 전체(all: true)를 새 프롬프트로 백그라운드 재추출한다(CLAUDE.md 7장).
     * 공지가 바뀐 것이 아니라 모델·프롬프트가 바뀐 것이라 알림을 보내지 않고 revision·변경 요약·변경 기록도 건드리지 않는다(Notice.replaceCard).
     * 잔액 부족·429·5xx로 멈추면 직전 응답의 startedAt을 extractedBefore에 넣어 다시 부르면 이미 끝낸 공지를 건너뛰고 이어서 한다.
     */
    public ReExtractStart startReExtract(BulkReExtractRequest request) {
        validateRequest(request);
        if (!llmProperties.configured()) {
            throw new BusinessException(ErrorCode.LLM_NOT_CONFIGURED);
        }
        // 확인과 시작 사이에 매시간 배치나 두 번째 요청이 끼어들지 않도록 여기서 먼저 잡는다.
        if (!batchRunning.compareAndSet(false, true)) {
            return new ReExtractStart(false, true, 0, null);
        }
        try {
            Instant startedAt = Instant.now();
            Instant cutoff = request != null && request.extractedBefore() != null
                    ? request.extractedBefore().toInstant() : startedAt;
            List<Long> ids = selectReExtractIds(request, startedAt, cutoff);
            if (ids.isEmpty()) {
                batchRunning.set(false);
                return new ReExtractStart(false, false, 0, null);
            }
            background.submit(() -> {
                try {
                    runHeld("re-extraction", ids, true, true, cutoff);
                } catch (Throwable t) {
                    log.error("re-extraction background task failed", t);
                } finally {
                    batchRunning.set(false);
                }
            });
            return new ReExtractStart(true, true, ids.size(), startedAt);
        } catch (RuntimeException e) {
            batchRunning.set(false);
            throw e;
        }
    }

    /** 본문 없는 기존 호출 호환용: 시작했으면 대상 수, 대상 없으면 0, 다른 추출이 돌고 있으면 null */
    public Integer startReExtractOutdated() {
        ReExtractStart result = startReExtract(null);
        if (!result.started() && result.running()) {
            return null;
        }
        return result.candidates();
    }

    static void validateRequest(BulkReExtractRequest request) {
        if (request == null) {
            return;
        }
        boolean hasIds = request.noticeIds() != null;
        boolean all = Boolean.TRUE.equals(request.all());
        if (hasIds && all) {
            throw new InvalidFieldException("all", "noticeIds와 all을 함께 보낼 수 없습니다.");
        }
        if (hasIds && request.noticeIds().isEmpty()) {
            throw new InvalidFieldException("noticeIds", "공지 ID를 하나 이상 넣어 주세요.");
        }
        if (hasIds && request.noticeIds().stream().anyMatch(Objects::isNull)) {
            throw new InvalidFieldException("noticeIds", "공지 ID가 비어 있습니다.");
        }
        if (!hasIds && !all) {
            throw new InvalidFieldException("all", "noticeIds 또는 all: true 중 하나를 지정해야 합니다.");
        }
    }

    List<Long> selectReExtractIds(BulkReExtractRequest request, Instant now, Instant cutoff) {
        if (request == null) {
            return outdatedCardIds(now);
        }
        if (request.noticeIds() != null) {
            return noticeRepository.findReExtractIdsByIds(request.noticeIds(), cutoff);
        }
        return noticeRepository.findAllCardIdsPostedSince(extractionWindow.since(now), cutoff);
    }

    List<Long> outdatedCardIds(Instant now) {
        return noticeRepository.findCardRowsPostedSince(extractionWindow.since(now)).stream()
                .filter(row -> row.card() != null && row.card().kind() == null)
                .map(NoticeCardRow::id)
                .toList();
    }

    @PreDestroy
    void shutdown() {
        background.shutdownNow();
    }

    /**
     * 공지 ID 목록을 차례로 추출한다. 네트워크·429·5xx·키 문제면 바로 멈추고, 공지 하나의 400은 건너뛰되 연속 3건이면 멈춘다(CLAUDE.md 8.3).
     *
     * @param force   상태와 관계없이 다시 추출한다(재추출)
     * @param upgrade 일괄 재추출: 알림 없이, 변경 기록 없이 카드만 바꾼다
     */
    BatchReport runBatch(String label, Supplier<List<Long>> candidates, boolean force, boolean upgrade) {
        return runBatch(label, candidates, force, upgrade, null);
    }

    BatchReport runBatch(String label, Supplier<List<Long>> candidates, boolean force, boolean upgrade,
                         Instant skipExtractedAtOrAfter) {
        if (!batchRunning.compareAndSet(false, true)) {
            log.info("{} skipped: another extraction batch is running", label);
            return new BatchReport(0, 0, 0);
        }
        try {
            return runHeld(label, candidates.get(), force, upgrade, skipExtractedAtOrAfter);
        } finally {
            batchRunning.set(false);
        }
    }

    /** batchRunning을 이미 잡은 상태에서 돈다. 해제는 부른 쪽이 한다. */
    BatchReport runHeld(String label, List<Long> ids, boolean force, boolean upgrade,
                        Instant skipExtractedAtOrAfter) {
        int extracted = 0;
        int needsOriginal = 0;
        int retryLater = 0;
        int consecutiveRejected = 0;
        RobotsPolicy robots = attachmentCollector.newRobotsPolicy();
        List<String> departments = departmentDirectory.officialNames();
        log.info("{} started: {} notices", label, ids.size());
        for (Long noticeId : ids) {
            CardExtractor.Outcome outcome;
            try {
                outcome = extractOne(noticeId, force, upgrade, skipExtractedAtOrAfter, robots, departments);
            } catch (RuntimeException e) {
                log.warn("{} failed for notice {}: {}", label, noticeId, e.toString());
                continue;
            }
            if (outcome == null) {
                continue;
            }
            if (outcome instanceof CardExtractor.RetryLater r && r.noticeRejected()) {
                retryLater++;
                if (++consecutiveRejected < MAX_CONSECUTIVE_REJECTED) {
                    log.warn("notice {} rejected by llm; skipping: {}", noticeId, r.message());
                    continue;
                }
                log.warn("{} stopped after {} rejected requests", label, consecutiveRejected);
                BatchReport stopped = new BatchReport(extracted, needsOriginal, retryLater);
                log.info("{} finished: {}", label, stopped);
                return stopped;
            }
            consecutiveRejected = 0;
            switch (outcome) {
                case CardExtractor.Extracted e -> extracted++;
                case CardExtractor.Rejected r -> needsOriginal++;
                case CardExtractor.RetryLater r -> {
                    retryLater++;
                    log.warn("{} stopped at notice {}: {}", label, noticeId, r.message());
                    BatchReport stopped = new BatchReport(extracted, needsOriginal, retryLater);
                    log.info("{} finished: {}", label, stopped);
                    return stopped;
                }
            }
        }
        BatchReport report = new BatchReport(extracted, needsOriginal, retryLater);
        log.info("{} finished: {}", label, report);
        return report;
    }

    /** 내부 API용. 상태와 관계없이 다시 추출한다. 배치 전체가 아니라 공지 단위 락만 잡는다. */
    public CardExtractor.Outcome reExtract(Long noticeId) {
        if (!llmProperties.configured()) {
            throw new BusinessException(ErrorCode.LLM_NOT_CONFIGURED);
        }
        return extractOne(noticeId, true, false, null, attachmentCollector.newRobotsPolicy(),
                departmentDirectory.officialNames());
    }

    /** @param departments 공식 학과 이름. 배치에서는 시작할 때 한 번만 읽어 넘긴다 */
    private CardExtractor.Outcome extractOne(Long noticeId, boolean force, boolean upgrade,
                                             Instant skipExtractedAtOrAfter, RobotsPolicy robots,
                                             List<String> departments) {
        ReentrantLock lock = lockFor(noticeId);
        lock.lock();
        try {
            Notice notice = noticeRepository.findById(noticeId).orElse(null);
            if (notice == null) {
                if (force) {
                    throw new BusinessException(ErrorCode.NOTICE_NOT_FOUND);
                }
                return null;
            }
            if (!force && notice.getExtractionStatus() != ExtractionStatus.PENDING) {
                return null;
            }
            if (upgrade && skipExtractedAtOrAfter != null && notice.getExtractedAt() != null
                    && !notice.getExtractedAt().isBefore(skipExtractedAtOrAfter)) {
                return null;
            }
            if (notice.getBodyHash() == null || (!hasBody(notice) && !notice.hasAttachments())) {
                if (force && !upgrade) {
                    throw new BusinessException(ErrorCode.NOTICE_BODY_MISSING);
                }
                return null;
            }

            String expectedBodyHash = notice.getBodyHash();
            List<AttachmentText> collectedAttachments = notice.getAttachmentTexts();
            if (notice.hasAttachments() && !notice.attachmentsCollected()) {
                List<AttachmentText> downloaded = attachmentCollector.collect(
                        notice.getTitle(), notice.getAttachments(), robots);
                Instant collectedAt = Instant.now();
                Boolean saved = transactionTemplate.execute(status -> {
                    Notice fresh = noticeRepository.findById(noticeId).orElse(null);
                    if (fresh == null || !Objects.equals(fresh.getBodyHash(), expectedBodyHash)) {
                        return false;
                    }
                    fresh.applyAttachmentTexts(downloaded, collectedAt);
                    noticeRepository.save(fresh);
                    return true;
                });
                if (!Boolean.TRUE.equals(saved)) {
                    log.info("notice {} bodyHash changed during attachment collection; keeping PENDING", noticeId);
                    return null;
                }
                collectedAttachments = downloaded;
            }

            Map<String, String> attachmentTexts = readTexts(collectedAttachments);
            if (!hasBody(notice) && attachmentTexts.isEmpty()) {
                log.info("notice {} has no body and no readable attachment", notice.getArticleNo());
                Instant now = Instant.now();
                transactionTemplate.executeWithoutResult(status -> {
                    Notice fresh = noticeRepository.findById(noticeId).orElse(null);
                    if (fresh == null || !Objects.equals(fresh.getBodyHash(), expectedBodyHash)) {
                        return;
                    }
                    boolean wasSimulated = fresh.isSimulated();
                    fresh.markNeedsOriginal(ExtractionReason.ATTACHMENT_UNREADABLE, now);
                    noticeRepository.save(fresh);
                    if (wasSimulated) {
                        clearSimulatedRecords(noticeId);
                    }
                });
                return new CardExtractor.Rejected(List.of("본문이 없고 읽은 첨부도 없습니다."), 0,
                        ExtractionReason.ATTACHMENT_UNREADABLE);
            }

            LocalDate postedAt = notice.getPostedAt().atZone(KoreanTime.ZONE).toLocalDate();
            CardExtractor.Input input = new CardExtractor.Input(notice.getTitle(), notice.getDepartment(), postedAt,
                    notice.getBodyText(), attachmentTexts, departments);
            CardExtractor.Outcome outcome = extractor.extract(input, LocalDate.now(KoreanTime.ZONE));
            Instant now = Instant.now();
            switch (outcome) {
                case CardExtractor.Extracted e -> {
                    SavedCard savedCard = transactionTemplate.execute(status -> {
                        Notice fresh = noticeRepository.findById(noticeId).orElse(null);
                        if (fresh == null || !Objects.equals(fresh.getBodyHash(), expectedBodyHash)) {
                            log.info("notice {} bodyHash changed during extraction; keeping PENDING", noticeId);
                            return null;
                        }
                        CardExtractor.Deadline deadline = e.deadline();
                        boolean wasSimulated = fresh.isSimulated();
                        if (upgrade) {
                            fresh.replaceCard(e.card(), deadline == null ? null : deadline.at(),
                                    deadline != null && deadline.allDay(), e.model(), now);
                            noticeRepository.save(fresh);
                            if (wasSimulated) {
                                clearSimulatedRecords(noticeId);
                            }
                            return null;
                        }
                        Card previousCard = fresh.originalCardOrCurrent();
                        List<CardDiff.CardChange> changes = fresh.applyCard(
                                e.card(),
                                deadline == null ? null : deadline.at(),
                                deadline != null && deadline.allDay(),
                                e.model(),
                                now);
                        noticeRepository.save(fresh);
                        if (wasSimulated) {
                            clearSimulatedRecords(noticeId);
                        }
                        if (!changes.isEmpty()) {
                            noticeChangeRepository.saveAll(changes.stream()
                                    .map(change -> NoticeChange.of(fresh.getId(), fresh.getRevision(), change, now))
                                    .toList());
                            log.info("notice {} changed (revision {}): {}", fresh.getArticleNo(), fresh.getRevision(),
                                    fresh.getChangeSummary());
                        }
                        return new SavedCard(fresh, changes, previousCard);
                    });
                    if (savedCard != null) {
                        noticeAlerts.onCardSaved(savedCard.notice(), savedCard.changes(), savedCard.previousCard());
                    }
                }
                case CardExtractor.Rejected r -> {
                    log.info("notice {} needs original ({}): {}", notice.getArticleNo(), r.reason(), r.errors());
                    transactionTemplate.executeWithoutResult(status -> {
                        Notice fresh = noticeRepository.findById(noticeId).orElse(null);
                        if (fresh == null || !Objects.equals(fresh.getBodyHash(), expectedBodyHash)) {
                            return;
                        }
                        boolean wasSimulated = fresh.isSimulated();
                        fresh.markNeedsOriginal(r.reason(), now);
                        noticeRepository.save(fresh);
                        if (wasSimulated) {
                            clearSimulatedRecords(noticeId);
                        }
                    });
                }
                case CardExtractor.RetryLater r -> {
                }
            }
            return outcome;
        } finally {
            lock.unlock();
        }
    }

    private void clearSimulatedRecords(Long noticeId) {
        noticeChangeRepository.deleteAllByNoticeIdAndSimulatedTrue(noticeId);
        pushLogRepository.deleteAllByNoticeIdAndSimulatedTrue(noticeId);
    }

    private static Map<String, String> readTexts(List<AttachmentText> texts) {
        Map<String, String> read = new LinkedHashMap<>();
        if (texts != null) {
            texts.stream().filter(AttachmentText::read).forEach(text -> read.putIfAbsent(text.name(), text.text()));
        }
        return read;
    }

    private static boolean hasBody(Notice notice) {
        return notice.getBodyText() != null && !notice.getBodyText().isBlank();
    }
}
