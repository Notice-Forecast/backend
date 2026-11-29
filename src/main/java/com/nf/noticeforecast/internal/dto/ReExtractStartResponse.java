package com.nf.noticeforecast.internal.dto;

import io.swagger.v3.oas.annotations.media.Schema;

public record ReExtractStartResponse(
        @Schema(description = "이번 요청으로 시작했으면 true. 다른 추출이 돌고 있으면 false", example = "true") boolean started,
        @Schema(description = "지금 추출이 돌고 있으면 true", example = "true") boolean running,
        @Schema(description = "다시 추출할 공지 수. 시작하지 않았으면 0", example = "312") int candidates) {
}
