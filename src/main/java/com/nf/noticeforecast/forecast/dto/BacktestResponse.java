package com.nf.noticeforecast.forecast.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.nf.noticeforecast.forecast.BacktestOutcome;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.OffsetDateTime;
import java.util.List;

public record BacktestResponse(
        @Schema(example = "4", requiredMode = Schema.RequiredMode.REQUIRED) int hit,
        @Schema(example = "5", requiredMode = Schema.RequiredMode.REQUIRED) int total,
        @Schema(nullable = true, description = "실제 게시일과 예측 중심의 차이 절댓값 평균(일, 소수 한 자리). 실제 회차가 없거나 실행 전이면 null",
                example = "3.4", requiredMode = Schema.RequiredMode.REQUIRED) Double meanErrorDays,
        @Schema(nullable = true, description = "계산 시각. 실행 전이면 null",
                example = "2026-12-01T09:00:00+09:00", requiredMode = Schema.RequiredMode.REQUIRED) OffsetDateTime computedAt,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) List<Item> items
) {

    public record Item(
            @Schema(example = "7", requiredMode = Schema.RequiredMode.REQUIRED) Long seriesId,
            @Schema(example = "동계 기숙사 모집", requiredMode = Schema.RequiredMode.REQUIRED) String name,
            @Schema(example = "2026-11-09", requiredMode = Schema.RequiredMode.REQUIRED) String predictedFrom,
            @Schema(example = "2026-11-15", requiredMode = Schema.RequiredMode.REQUIRED) String predictedTo,
            @Schema(nullable = true, description = "실제 게시일(YYYY-MM-DD). MISSING이면 null",
                    example = "2026-11-12", requiredMode = Schema.RequiredMode.REQUIRED) String actual,
            @Schema(example = "HIT", requiredMode = Schema.RequiredMode.REQUIRED) BacktestOutcome result,
            @JsonInclude(JsonInclude.Include.NON_NULL)
            @Schema(nullable = true, description = "EARLY·LATE일 때 예측 중심에서 며칠 차이. HIT·MISSING이면 생략",
                    example = "5") Integer offsetDays
    ) {
    }
}
