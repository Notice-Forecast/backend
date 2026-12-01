package com.nf.noticeforecast.notice;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import com.nf.noticeforecast.attachment.AttachmentText;
import com.nf.noticeforecast.extract.card.Card;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Getter
@Entity
@Table(name = "notice",
        uniqueConstraints = @UniqueConstraint(name = "uk_notice_source_article", columnNames = {"source_id", "article_no"}))
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Notice {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long sourceId;

    @Column(nullable = false)
    private Long articleNo;

    @Column(nullable = false, length = 500)
    private String title;

    @Column(length = 100)
    private String department;

    // enum 그대로 매핑하면 Hibernate가 허용 값 CHECK 제약을 만들고, ddl-auto=update는 값이 바뀌어도
    // 제약을 고치지 않아 새 값 저장이 실패한다. 그래서 문자열로 저장하고 getter에서 enum으로 바꾼다.
    @Getter(AccessLevel.NONE)
    @Column(length = 20)
    private String category;

    @Column(nullable = false)
    private Instant postedAt;

    @Column(nullable = false, length = 500)
    private String sourceUrl;

    @Column(length = 16_777_215)
    private String bodyText;

    @Column(length = 64)
    private String bodyHash;

    @JdbcTypeCode(SqlTypes.JSON)
    private List<NoticeAttachment> attachments;

    /** 마스킹한 첨부 텍스트(CLAUDE.md 8.5). 아직 받지 않았으면 null. 본문 해시나 첨부 목록이 바뀌면 null로 돌려 다시 받는다. */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(columnDefinition = "json")
    private List<AttachmentText> attachmentTexts;

    private Instant deadlineAt;

    /** 마감에 시각이 없으면 true. 이때 deadline_at은 그날 00:00 KST이고 그날이 끝날 때까지 마감 전으로 본다(11/27 결정). */
    @Column(nullable = false)
    private boolean deadlineAllDay;

    @Getter(AccessLevel.NONE)
    @Column(nullable = false, length = 20)
    private String extractionStatus;

    @Getter(AccessLevel.NONE)
    @Column(length = 30)
    private String extractionReason;

    @JdbcTypeCode(SqlTypes.JSON)
    private Card card;

    /** 카드 추출에 사용한 LLM 모델(CLAUDE.md 7장, 11/29 추가). 추출 전·원문 확인 필요·기존 행은 null */
    @Column(length = 50)
    private String extractionModel;

    private Instant extractedAt;

    /** 공지 계열(forecast_series). 계열 판별 전에는 null */
    private Long seriesId;

    /** 마지막 변경의 요약 문구(서버 규칙, 11/28 결정). 바뀐 적이 없으면 null */
    @Column(length = 500)
    private String changeSummary;

    @Column(nullable = false)
    private int revision;

    /** 공지 종류 APPLY(신청형)·INFO(안내형). 카드가 없으면 제목으로 정한다(CLAUDE.md 16.1, NoticeClassifier) */
    @Column(length = 10)
    private String kind;

    /** 목록의 topic. 카드의 category, 카드가 없으면 제목에 "기숙사"가 있을 때만 DORM(CLAUDE.md 16.4) */
    @Column(length = 20)
    private String topic;

    /** 목록(openOnly)에서 닫히는 시각. null이면 계속 열림(CLAUDE.md 16.2) */
    private Instant closesAt;

    /** 시연용 가상 변경이 적용된 상태면 true(CLAUDE.md 9.4). 되돌리거나 원문이 바뀌어 재추출되면 false로 돌아간다. */
    @Column(nullable = false)
    private boolean simulated;

    @JdbcTypeCode(SqlTypes.JSON)
    private Card originalCard;

    @Column(length = 500)
    private String originalChangeSummary;

    private Instant originalDeadlineAt;

    @Column(nullable = false)
    private boolean originalDeadlineAllDay;

    private Integer originalRevision;

    @Column(nullable = false)
    private Instant createdAt;

    @Column(nullable = false)
    private Instant updatedAt;

    @Builder
    private Notice(Long sourceId, Long articleNo, String title, String department, NoticeCategory category,
                   Instant postedAt, String sourceUrl, String bodyText, String bodyHash,
                   List<NoticeAttachment> attachments, Instant deadlineAt, ExtractionStatus extractionStatus,
                   ExtractionReason extractionReason, Instant now) {
        this.sourceId = sourceId;
        this.articleNo = articleNo;
        this.title = title;
        this.department = department;
        this.category = category == null ? null : category.name();
        this.postedAt = postedAt;
        this.sourceUrl = sourceUrl;
        this.bodyText = bodyText;
        this.bodyHash = bodyHash;
        this.attachments = attachments;
        this.deadlineAt = deadlineAt;
        this.extractionStatus = extractionStatus.name();
        this.extractionReason = extractionReason == null ? null : extractionReason.name();
        this.revision = 0;
        this.createdAt = now;
        this.updatedAt = now;
        reclassify();
    }

    /** 종류·분류·닫히는 시각을 지금 제목·카드·마감으로 다시 정한다. 값이 바뀌면 true */
    public boolean reclassify() {
        NoticeClassifier.Classification c = NoticeClassifier.classify(title, card, postedAt, deadlineAt, deadlineAllDay);
        boolean changed = !Objects.equals(kind, c.kind()) || !Objects.equals(topic, c.topic())
                || !Objects.equals(closesAt, c.closesAt());
        this.kind = c.kind();
        this.topic = c.topic();
        this.closesAt = c.closesAt();
        return changed;
    }

    public NoticeCategory getCategory() {
        return category == null ? null : NoticeCategory.valueOf(category);
    }

    public ExtractionStatus getExtractionStatus() {
        return ExtractionStatus.valueOf(extractionStatus);
    }

    public ExtractionReason getExtractionReason() {
        return extractionReason == null ? null : ExtractionReason.valueOf(extractionReason);
    }

    public boolean hasAttachments() {
        return attachments != null && !attachments.isEmpty();
    }

    public boolean attachmentsCollected() {
        return attachmentTexts != null;
    }

    public void applyAttachmentTexts(List<AttachmentText> texts, Instant now) {
        this.attachmentTexts = List.copyOf(texts);
        this.updatedAt = now;
    }

    /**
     * 새 카드를 저장한다(CLAUDE.md 8.4). 이전 카드가 없으면(첫 카드) revision을 올리고, 있으면 바뀐 항목이 있을 때만 올린다.
     * 바뀐 항목이 있으면 변경 요약도 새로 쓴다. 바뀐 항목 기록(notice_change)은 호출한 쪽이 이 revision으로 남긴다.
     *
     * @return 바뀐 항목. 이전 카드가 없으면 빈 목록
     */
    public List<CardDiff.CardChange> applyCard(Card card, Instant deadlineAt, boolean deadlineAllDay, Instant now) {
        return applyCard(card, deadlineAt, deadlineAllDay, null, now);
    }

    public List<CardDiff.CardChange> applyCard(Card card, Instant deadlineAt, boolean deadlineAllDay,
                                               String extractionModel, Instant now) {
        Card baseCard = originalCardOrCurrent();
        if (this.simulated) {
            this.revision = originalRevisionOrCurrent();
            this.changeSummary = this.originalChangeSummary;
        }
        List<CardDiff.CardChange> changes = CardDiff.diff(baseCard, card);
        if (baseCard == null || !changes.isEmpty()) {
            this.revision++;
        }
        if (!changes.isEmpty()) {
            this.changeSummary = ChangeSummaries.of(changes);
        }
        this.card = card;
        this.deadlineAt = deadlineAt;
        this.deadlineAllDay = deadlineAt != null && deadlineAllDay;
        this.extractionStatus = ExtractionStatus.DONE.name();
        this.extractionReason = null;
        this.extractionModel = extractionModel;
        this.extractedAt = now;
        this.updatedAt = now;
        clearSimulation();
        reclassify();
        return changes;
    }

    /**
     * 예전 형식 카드를 새 프롬프트로 다시 만든 카드로 바꾼다(일괄 재추출, 11/29). 공지가 바뀐 것이 아니라 모델·프롬프트가 바뀐 것이라
     * revision·변경 요약은 그대로 두고 변경 기록도 남기지 않는다.
     */
    public void replaceCard(Card card, Instant deadlineAt, boolean deadlineAllDay, Instant now) {
        replaceCard(card, deadlineAt, deadlineAllDay, null, now);
    }

    public void replaceCard(Card card, Instant deadlineAt, boolean deadlineAllDay,
                            String extractionModel, Instant now) {
        if (this.simulated) {
            this.revision = originalRevisionOrCurrent();
            this.changeSummary = this.originalChangeSummary;
        }
        this.card = card;
        this.deadlineAt = deadlineAt;
        this.deadlineAllDay = deadlineAt != null && deadlineAllDay;
        this.extractionStatus = ExtractionStatus.DONE.name();
        this.extractionReason = null;
        this.extractionModel = extractionModel;
        this.extractedAt = now;
        this.updatedAt = now;
        clearSimulation();
        reclassify();
    }

    /**
     * 시연용 가상 변경을 적용한다(CLAUDE.md 9.4). 처음 적용할 때 원래 카드·마감·요약·revision을 저장해 두고,
     * 실제 변경과 같게 revision·changeSummary를 갱신한다.
     */
    public List<CardDiff.CardChange> applySimulatedCard(Card simulatedCard, Instant deadlineAt, boolean deadlineAllDay,
                                                        Instant now) {
        if (!this.simulated) {
            this.originalCard = this.card;
            this.originalChangeSummary = this.changeSummary;
            this.originalDeadlineAt = this.deadlineAt;
            this.originalDeadlineAllDay = this.deadlineAllDay;
            this.originalRevision = this.revision;
        }
        List<CardDiff.CardChange> changes = CardDiff.diff(this.card, simulatedCard);
        if (!changes.isEmpty()) {
            this.revision++;
            this.changeSummary = ChangeSummaries.of(changes);
        }
        this.card = simulatedCard;
        this.deadlineAt = deadlineAt;
        this.deadlineAllDay = deadlineAt != null && deadlineAllDay;
        this.simulated = true;
        this.updatedAt = now;
        reclassify();
        return changes;
    }

    /** 시연용 가상 변경을 되돌린다(CLAUDE.md 9.4). 가상 변경 상태가 아니면 아무것도 하지 않고 false를 돌려준다. */
    public boolean revertSimulation(Instant now) {
        if (!this.simulated) {
            return false;
        }
        this.card = this.originalCard;
        this.changeSummary = this.originalChangeSummary;
        this.deadlineAt = this.originalDeadlineAt;
        this.deadlineAllDay = this.originalDeadlineAllDay;
        if (this.originalRevision != null) {
            this.revision = this.originalRevision;
        }
        clearSimulation();
        this.updatedAt = now;
        reclassify();
        return true;
    }

    public Card originalCardOrCurrent() {
        return this.simulated && this.originalCard != null ? this.originalCard : this.card;
    }

    public Instant originalDeadlineAtOrCurrent() {
        return this.simulated ? this.originalDeadlineAt : this.deadlineAt;
    }

    public boolean originalDeadlineAllDayOrCurrent() {
        return this.simulated ? this.originalDeadlineAllDay : this.deadlineAllDay;
    }

    public int originalRevisionOrCurrent() {
        return this.simulated && this.originalRevision != null ? this.originalRevision : this.revision;
    }

    private void clearSimulation() {
        this.simulated = false;
        this.originalCard = null;
        this.originalChangeSummary = null;
        this.originalDeadlineAt = null;
        this.originalDeadlineAllDay = false;
        this.originalRevision = null;
    }

    /**
     * 카드의 학과 조건 값만 공식 학과 이름으로 고친 카드로 바꾼다(11/29, CardDepartmentBackfill). 내용이 바뀐 것이 아니라 표기만
     * 맞춘 것이라 revision·변경 기록·추출 시각은 그대로 둔다.
     */
    public void rewriteCard(Card card, Instant now) {
        this.card = card;
        this.updatedAt = now;
    }

    /** 카드는 null로 두고, 제목에서 읽은 마감(deadline_at)은 그대로 둔다(CLAUDE.md 8.1). */
    public void markNeedsOriginal(ExtractionReason reason, Instant now) {
        if (this.simulated) {
            this.revision = originalRevisionOrCurrent();
            this.changeSummary = this.originalChangeSummary;
            this.deadlineAt = this.originalDeadlineAt;
            this.deadlineAllDay = this.originalDeadlineAllDay;
        }
        this.card = null;
        this.extractionStatus = ExtractionStatus.NEEDS_ORIGINAL.name();
        this.extractionReason = reason.name();
        this.extractionModel = null;
        this.extractedAt = now;
        this.updatedAt = now;
        clearSimulation();
        reclassify();
    }

    public boolean refreshBody(Notice recrawled, Instant now) {
        if (Objects.equals(bodyHash, recrawled.bodyHash) && Objects.equals(attachments, recrawled.attachments)) {
            return false;
        }
        this.attachmentTexts = null;
        this.title = recrawled.title;
        this.bodyText = recrawled.bodyText;
        this.bodyHash = recrawled.bodyHash;
        this.attachments = recrawled.attachments;
        // 일반 공지는 다시 받은 값에 마감이 없다(AI가 채운다). 재추출 전까지 마감 임박 알림과 마감 전 변경 확인에서
        // 빠지지 않도록, 제목에서 새 마감을 읽은 경우에만 바꾼다.
        if (recrawled.deadlineAt != null) {
            this.deadlineAt = recrawled.deadlineAt;
            this.deadlineAllDay = recrawled.deadlineAllDay;
        }
        this.extractionStatus = recrawled.extractionStatus;
        this.extractionReason = recrawled.extractionReason;
        this.updatedAt = now;
        reclassify();
        return true;
    }
}
