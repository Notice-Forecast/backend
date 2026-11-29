package com.nf.noticeforecast.internal.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.OffsetDateTime;

public record ReExtractStartResponse(
        @Schema(description = "이번 요청으로 시작했으면 true. 다른 추출이 돌고 있거나 대상이 없으면 false", example = "true",
                requiredMode = Schema.RequiredMode.REQUIRED) boolean started,
        @Schema(description = "지금 추출이 돌고 있으면 true", example = "true",
                requiredMode = Schema.RequiredMode.REQUIRED) boolean running,
        @Schema(description = "다시 추출할 공지 수. 시작하지 않았으면 0", example = "20",
                requiredMode = Schema.RequiredMode.REQUIRED) int candidates,
        @Schema(nullable = true, description = "이번 재추출 시작 시각. 중단 후 이어서 돌릴 때 extractedBefore에 넣는다. 시작하지 않았으면 null",
                example = "2026-12-01T10:00:00+09:00",
                requiredMode = Schema.RequiredMode.REQUIRED) OffsetDateTime startedAt) {
}
