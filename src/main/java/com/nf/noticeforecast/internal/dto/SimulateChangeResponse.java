package com.nf.noticeforecast.internal.dto;

import io.swagger.v3.oas.annotations.media.Schema;

public record SimulateChangeResponse(
        @Schema(example = "1024", requiredMode = Schema.RequiredMode.REQUIRED) Long noticeId,
        @Schema(example = "2", requiredMode = Schema.RequiredMode.REQUIRED) int revision,
        @Schema(description = "시연용 가상 변경 상태면 true", example = "true",
                requiredMode = Schema.RequiredMode.REQUIRED) boolean isSimulated,
        @Schema(nullable = true, example = "신청 마감이 11/16 18:00에서 11/18 18:00로 바뀌었어요.",
                requiredMode = Schema.RequiredMode.REQUIRED) String changeSummary
) {
}
