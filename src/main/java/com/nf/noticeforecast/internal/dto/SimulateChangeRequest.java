package com.nf.noticeforecast.internal.dto;

import io.swagger.v3.oas.annotations.media.Schema;

public record SimulateChangeRequest(
        @Schema(description = "바꿀 일정 항목. APPLY_START, APPLY_END, DOCUMENT, EVENT 중 하나",
                example = "APPLY_END", requiredMode = Schema.RequiredMode.REQUIRED) String field,
        @Schema(description = "새 날짜·시각. +09:00 시각 또는 YYYY-MM-DD 날짜",
                example = "2026-11-18T18:00:00+09:00", requiredMode = Schema.RequiredMode.REQUIRED) String after
) {
}
