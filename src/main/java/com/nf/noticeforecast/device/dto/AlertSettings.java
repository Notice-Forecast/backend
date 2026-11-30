package com.nf.noticeforecast.device.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;

public record AlertSettings(
        @Schema(description = "신청형 새 공지 알림", example = "true") @NotNull(message = "필수 값입니다.") Boolean newNotice,
        @Schema(description = "준비 시작 알림", example = "true") @NotNull(message = "필수 값입니다.") Boolean prepStart,
        @Schema(description = "공지 변경 알림", example = "true") @NotNull(message = "필수 값입니다.") Boolean noticeChanged,
        @Schema(description = "마감 임박 알림", example = "true") @NotNull(message = "필수 값입니다.") Boolean deadline,
        @Schema(description = "안내형 새 공지 알림(11/30). 저장할 때 생략하면 지금 값을 유지하고, 응답에는 항상 온다",
                example = "true", nullable = true) Boolean infoNotice,
        @Schema(description = "구독한 예보 계열 게시 알림(SERIES_POSTED, 11/30). 구독은 그대로 두고 알림만 끈다. "
                + "저장할 때 생략하면 지금 값을 유지하고, 응답에는 항상 온다",
                example = "true", nullable = true) Boolean seriesPosted
) {
}
