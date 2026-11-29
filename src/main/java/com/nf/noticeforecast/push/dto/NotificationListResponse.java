package com.nf.noticeforecast.push.dto;

import com.nf.noticeforecast.push.PushType;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.OffsetDateTime;
import java.util.List;

public record NotificationListResponse(
        @Schema(description = "최근 7일 이 기기로 보낸 알림 수(테스트 푸시·가상 변경 제외)", example = "3",
                requiredMode = Schema.RequiredMode.REQUIRED) int sentLastWeek,
        @Schema(description = "이 기기가 보는 사이트(본교 + 주전공·추가 전공 학과)에 최근 7일 게시된 공지 수", example = "42",
                requiredMode = Schema.RequiredMode.REQUIRED) long newNoticesLastWeek,
        @Schema(description = "최근 7일 알림 목록, sentAt 최신순",
                requiredMode = Schema.RequiredMode.REQUIRED) List<Item> items
) {

    @Schema(name = "NotificationItem")
    public record Item(
            @Schema(example = "101", requiredMode = Schema.RequiredMode.REQUIRED) Long id,
            @Schema(example = "DEADLINE", requiredMode = Schema.RequiredMode.REQUIRED) PushType type,
            @Schema(nullable = true, description = "공지와 연결되지 않은 알림이면 null", example = "1024",
                    requiredMode = Schema.RequiredMode.REQUIRED) Long noticeId,
            @Schema(nullable = true, description = "발송 시 제목. 이 API 도입 전 기존 기록은 null 가능",
                    example = "계절학기 수강신청 내일 17:00 마감",
                    requiredMode = Schema.RequiredMode.REQUIRED) String title,
            @Schema(nullable = true, description = "발송 시 본문. 이 API 도입 전 기존 기록은 null 가능",
                    example = "신청 예정으로 둔 공지예요.",
                    requiredMode = Schema.RequiredMode.REQUIRED) String body,
            @Schema(example = "2026-11-29T10:00:00+09:00",
                    requiredMode = Schema.RequiredMode.REQUIRED) OffsetDateTime sentAt
    ) {
    }
}
