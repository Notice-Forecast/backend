package com.nf.noticeforecast.internal.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.OffsetDateTime;
import java.util.List;

/**
 * 일괄 재추출 요청 본문(선택, CLAUDE.md 7장, 11/29).
 * 본문 없이 호출하면 kind가 없는 예전 형식 카드만 재추출한다.
 */
public record BulkReExtractRequest(
        @Schema(description = "재추출할 공지 ID 목록(본문이 있는 공지만 대상). all과 함께 보낼 수 없음",
                example = "[14, 53]") List<Long> noticeIds,
        @Schema(description = "true면 추출 범위(ExtractionWindow) 안의 카드 있는 공지 전부 재추출. noticeIds와 함께 보낼 수 없음",
                example = "true") Boolean all,
        @Schema(description = "이 시각보다 먼저 추출된 공지만 대상. 생략하면 이번 호출 시작 시각을 쓴다. 중단 후 이어서 돌릴 때 직전 응답의 startedAt을 넣는다",
                example = "2026-12-01T10:00:00+09:00") OffsetDateTime extractedBefore
) {
}
