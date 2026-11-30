package com.nf.noticeforecast.forecast.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.nf.noticeforecast.forecast.FollowNotify;
import com.nf.noticeforecast.forecast.FollowSource;
import com.nf.noticeforecast.forecast.ForecastConfidence;
import com.nf.noticeforecast.notice.NoticeCategory;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDate;
import java.util.List;

public record ForecastListResponse(
        @Schema(description = "내가 구독 중인 예보 계열", requiredMode = Schema.RequiredMode.REQUIRED)
        List<FollowingItem> following,
        @Schema(description = "추천 예보 계열(구독 중인 계열 제외). q가 있으면 검색 결과", requiredMode = Schema.RequiredMode.REQUIRED)
        List<RecommendedItem> recommended,
        @Schema(description = "내가 볼 수 있는 예보 계열 전체. 학교 계열과 내 주전공·추가 전공 학과 계열만 담고 다른 학과 계열은 뺀다(12/1). "
                + "구독 중인 계열은 학과와 상관없이 포함하고, 추천의 45일 제한·자격 거르기는 없다. 예상 시작일 빠른 순, 날짜가 없으면 맨 뒤. "
                + "q가 있으면 학과와 상관없이 검색 결과만 (11/30)", requiredMode = Schema.RequiredMode.REQUIRED)
        List<RecommendedItem> all
) {
    public record FollowingItem(
            @Schema(example = "12", requiredMode = Schema.RequiredMode.REQUIRED) Long seriesId,
            @Schema(example = "복수전공·부전공 변경 신청", requiredMode = Schema.RequiredMode.REQUIRED) String name,
            @Schema(example = "ACADEMIC", nullable = true, requiredMode = Schema.RequiredMode.REQUIRED) NoticeCategory category,
            @Schema(example = "2026-11-24", nullable = true, requiredMode = Schema.RequiredMode.REQUIRED) LocalDate expectedFrom,
            @Schema(example = "2026-11-26", nullable = true, requiredMode = Schema.RequiredMode.REQUIRED) LocalDate expectedTo,
            @Schema(example = "HIGH", requiredMode = Schema.RequiredMode.REQUIRED) ForecastConfidence confidence,
            @Schema(example = "4", requiredMode = Schema.RequiredMode.REQUIRED) int pastCount,
            @Schema(example = "RECOMMENDED", requiredMode = Schema.RequiredMode.REQUIRED) FollowSource source,
            @JsonProperty("notify")
            @Schema(name = "notify", example = "IMMEDIATE", requiredMode = Schema.RequiredMode.REQUIRED) FollowNotify notifyMode
    ) {
    }

    public record RecommendedItem(
            @Schema(example = "31", requiredMode = Schema.RequiredMode.REQUIRED) Long seriesId,
            @Schema(example = "학술연구장학생 신청", requiredMode = Schema.RequiredMode.REQUIRED) String name,
            @Schema(example = "SCHOLARSHIP", nullable = true, requiredMode = Schema.RequiredMode.REQUIRED) NoticeCategory category,
            @Schema(example = "2026-11-27", nullable = true, requiredMode = Schema.RequiredMode.REQUIRED) LocalDate expectedFrom,
            @Schema(example = "2026-12-03", nullable = true, requiredMode = Schema.RequiredMode.REQUIRED) LocalDate expectedTo,
            @Schema(example = "HIGH", requiredMode = Schema.RequiredMode.REQUIRED) ForecastConfidence confidence,
            @Schema(example = "4", requiredMode = Schema.RequiredMode.REQUIRED) int pastCount
    ) {
    }
}
