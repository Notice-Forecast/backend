package com.nf.noticeforecast.push;

import com.nf.noticeforecast.config.OpenApiConfig;
import com.nf.noticeforecast.device.CurrentDevice;
import com.nf.noticeforecast.device.Device;
import com.nf.noticeforecast.push.dto.NotificationListResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "기기")
@RestController
@RequiredArgsConstructor
@RequestMapping(value = "/api/v1/devices/me/notifications", produces = MediaType.APPLICATION_JSON_VALUE)
public class NotificationController {

    private final NotificationQueryService notificationQueryService;

    @Operation(summary = "최근 7일 알림 내역과 알림량",
            description = "최근 7일 동안 이 기기로 보낸 알림을 최신순으로 돌려준다. 테스트 푸시와 가상 변경 알림은 제외한다.",
            security = @SecurityRequirement(name = OpenApiConfig.DEVICE_ID))
    @GetMapping
    public NotificationListResponse list(@CurrentDevice Device device) {
        return notificationQueryService.recent(device);
    }
}
