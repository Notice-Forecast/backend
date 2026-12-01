package com.nf.noticeforecast.notice.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.nf.noticeforecast.extract.card.Card;
import com.nf.noticeforecast.notice.ExtractionReason;
import com.nf.noticeforecast.notice.ExtractionStatus;
import com.nf.noticeforecast.notice.MyStatus;
import com.nf.noticeforecast.notice.NoticeAttachment;
import com.nf.noticeforecast.notice.NoticeCategory;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.OffsetDateTime;
import java.util.List;

public record NoticeDetailResponse(
        @Schema(example = "1024", requiredMode = Schema.RequiredMode.REQUIRED) Long id,
        @Schema(example = "277795", requiredMode = Schema.RequiredMode.REQUIRED) Long articleNo,
        @Schema(example = "2026학년도 겨울 계절학기 수강신청 안내", requiredMode = Schema.RequiredMode.REQUIRED) String title,
        @Schema(nullable = true, example = "학사지원팀", requiredMode = Schema.RequiredMode.REQUIRED) String department,
        @Schema(example = "가톨릭대학교", requiredMode = Schema.RequiredMode.REQUIRED) String sourceName,
        @Schema(nullable = true, example = "ACADEMIC", requiredMode = Schema.RequiredMode.REQUIRED) NoticeCategory category,
        @Schema(example = "2026-11-17T00:00:00+09:00", requiredMode = Schema.RequiredMode.REQUIRED) OffsetDateTime postedAt,
        @Schema(example = "https://www.catholic.ac.kr/ko/campuslife/notice.do?mode=view&articleNo=277795",
                requiredMode = Schema.RequiredMode.REQUIRED) String sourceUrl,
        @Schema(nullable = true, description = "신청 마감. 원문 확인 필요 공지는 제목에서 읽은 마감. 날짜만 있으면 날짜만",
                example = "2026-11-21T17:00:00+09:00", requiredMode = Schema.RequiredMode.REQUIRED) String deadlineAt,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) List<NoticeAttachment> attachments,
        @Schema(example = "2", requiredMode = Schema.RequiredMode.REQUIRED) int revision,
        @Schema(example = "2026-11-18T14:10:00+09:00", requiredMode = Schema.RequiredMode.REQUIRED) OffsetDateTime updatedAt,
        @Schema(description = "시연용 가상 변경이면 true. 상세 화면에만 '가상' 표기", example = "false",
                requiredMode = Schema.RequiredMode.REQUIRED) boolean isSimulated,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) Extraction extraction,
        @Schema(nullable = true, description = "NEEDS_ORIGINAL이거나 아직 추출 전이면 null",
                requiredMode = Schema.RequiredMode.REQUIRED) Card card,
        @Schema(description = "같은 계열의 지난 회차(학기마다 첫 게시, 최근 3개). 계열이 없으면 빈 배열",
                requiredMode = Schema.RequiredMode.REQUIRED) List<PastRound> pastRounds,
        @Schema(nullable = true, example = "마감이 11/16에서 11/18로 연장됐어요.",
                requiredMode = Schema.RequiredMode.REQUIRED) String changeSummary,
        @Schema(description = "revision이 오른 기록, 최신순", requiredMode = Schema.RequiredMode.REQUIRED) List<Change> changes,
        @JsonInclude(JsonInclude.Include.NON_NULL)
        @Schema(description = "같은 계열의 직전 회차 비교. 계열이 없거나 직전 회차가 없거나, 둘 다 카드가 있고 자격 조건·서류가 같으면 필드를 생략")
        PreviousRound previousRound,
        @Schema(nullable = true, example = "PLANNED", requiredMode = Schema.RequiredMode.REQUIRED) MyStatus myStatus
) {

    public record PreviousRound(
            @Schema(example = "812", requiredMode = Schema.RequiredMode.REQUIRED) Long noticeId,
            @Schema(example = "2026-05-26T00:00:00+09:00", requiredMode = Schema.RequiredMode.REQUIRED) OffsetDateTime postedAt,
            @Schema(description = "직전 회차와 달라진 항목(자격 조건·서류). 카드가 없으면 빈 배열",
                    requiredMode = Schema.RequiredMode.REQUIRED) List<Difference> differences,
            @Schema(example = "자격 조건이 바뀌었어요.",
                    requiredMode = Schema.RequiredMode.REQUIRED) String summary
    ) {
    }

    public record Difference(
            @Schema(example = "APPLY_END", requiredMode = Schema.RequiredMode.REQUIRED) String field,
            @Schema(nullable = true, example = "2026-05-30", requiredMode = Schema.RequiredMode.REQUIRED) String before,
            @Schema(nullable = true, example = "2026-11-21", requiredMode = Schema.RequiredMode.REQUIRED) String after
    ) {
    }

    @Schema(name = "NoticeExtraction")
    public record Extraction(
            @Schema(example = "DONE", requiredMode = Schema.RequiredMode.REQUIRED) ExtractionStatus status,
            @Schema(nullable = true, example = "IMAGE_ONLY", requiredMode = Schema.RequiredMode.REQUIRED) ExtractionReason reason,
            @Schema(nullable = true, example = "2026-11-18T14:10:00+09:00",
                    requiredMode = Schema.RequiredMode.REQUIRED) OffsetDateTime extractedAt,
            @Schema(nullable = true, description = "카드 추출에 사용한 LLM 모델. 추출 전·원문 확인 필요·기존 기록은 null",
                    example = "claude-haiku-5-5", requiredMode = Schema.RequiredMode.REQUIRED) String model,
            @Schema(description = "텍스트를 읽어 AI 추출에 넣은 첨부 파일 이름 목록",
                    requiredMode = Schema.RequiredMode.REQUIRED) List<String> readAttachments,
            @Schema(nullable = true,
                    description = "개인정보를 가린 공지 본문 미리보기(최대 400자). 'AI가 읽은 과정' 스캔 표시용. 본문이 없거나 명단성 공지는 null",
                    example = "2026학년도 겨울 계절학기 수강신청을 아래와 같이 안내합니다...",
                    requiredMode = Schema.RequiredMode.REQUIRED) String bodyPreview
    ) {
    }

    public record PastRound(
            @Schema(example = "812", requiredMode = Schema.RequiredMode.REQUIRED) Long noticeId,
            @Schema(description = "제목. 앞의 부서 대괄호와 끝의 중국어 번역은 지운 값",
                    example = "2026학년도 여름 계절학기 수강신청 안내",
                    requiredMode = Schema.RequiredMode.REQUIRED) String title,
            @Schema(description = "게시일(YYYY-MM-DD)", example = "2026-05-26",
                    requiredMode = Schema.RequiredMode.REQUIRED) String postedAt
    ) {
    }

    public record Change(
            @Schema(example = "2", requiredMode = Schema.RequiredMode.REQUIRED) int revision,
            @Schema(example = "2026-11-15T21:04:00+09:00", requiredMode = Schema.RequiredMode.REQUIRED) OffsetDateTime changedAt,
            @Schema(example = "APPLY_END", requiredMode = Schema.RequiredMode.REQUIRED) String field,
            @Schema(nullable = true, example = "2026-11-16T18:00:00+09:00", requiredMode = Schema.RequiredMode.REQUIRED) String before,
            @Schema(nullable = true, example = "2026-11-18T18:00:00+09:00", requiredMode = Schema.RequiredMode.REQUIRED) String after
    ) {
    }
}
