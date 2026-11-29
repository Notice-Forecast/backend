package com.nf.noticeforecast.internal;

import com.nf.noticeforecast.config.OpenApiConfig;
import com.nf.noticeforecast.extract.ExtractionService;
import com.nf.noticeforecast.global.time.KoreanTime;
import com.nf.noticeforecast.internal.dto.BulkReExtractRequest;
import com.nf.noticeforecast.internal.dto.ReExtractResponse;
import com.nf.noticeforecast.internal.dto.ReExtractStartResponse;
import com.nf.noticeforecast.internal.dto.SimulateChangeRequest;
import com.nf.noticeforecast.internal.dto.SimulateChangeResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "내부")
@RestController
@RequiredArgsConstructor
@RequestMapping(value = "/api/v1/internal/notices", produces = MediaType.APPLICATION_JSON_VALUE)
public class InternalNoticeController {

    private final ExtractionService extractionService;
    private final SimulateChangeService simulateChangeService;

    @Operation(summary = "프롬프트 보정·예전 형식 카드 일괄 재추출",
            description = "본문 없이 호출하면 추출 범위(이번 학기 개시일 45일 전부터) 안의 kind 없는 예전 카드만 재추출한다. "
                    + "{ \"noticeIds\": [14, 53] }는 지정한 공지 중 본문이 있는 공지만, { \"all\": true }는 추출 범위 안의 카드 있는 공지 전부를 재추출한다. "
                    + "백그라운드로 돌고 바로 202를 돌려주며 알림·revision·변경 기록을 건드리지 않는다. 중단 후 응답의 startedAt을 extractedBefore에 넣어 다시 부르면 이미 끝낸 공지를 건너뛴다.",
            security = @SecurityRequirement(name = OpenApiConfig.ADMIN_KEY))
    @PostMapping("/re-extract")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public ReExtractStartResponse reExtractOutdated(@RequestBody(required = false) BulkReExtractRequest request) {
        ExtractionService.ReExtractStart result = extractionService.startReExtract(request);
        return new ReExtractStartResponse(result.started(), result.running(), result.candidates(),
                result.startedAt() == null ? null : KoreanTime.from(result.startedAt()));
    }

    @Operation(summary = "공지 하나 재추출", description = "상태와 관계없이 본문으로 AI 추출을 다시 하고 결과를 저장한다. 끝날 때까지 기다린다.",
            security = @SecurityRequirement(name = OpenApiConfig.ADMIN_KEY))
    @PostMapping("/{id}/re-extract")
    public ReExtractResponse reExtract(@PathVariable Long id) {
        return ReExtractResponse.from(extractionService.reExtract(id));
    }

    @Operation(summary = "시연용 가상 변경",
            description = "일정 항목(APPLY_START, APPLY_END, DOCUMENT, EVENT)의 날짜·시각을 바꿔 실제 변경 감지와 같은 경로(revision 상승, 변경 기록, 변경 요약, 공지 변경 푸시)를 태운다. 카드가 없는 공지는 409.",
            security = @SecurityRequirement(name = OpenApiConfig.ADMIN_KEY))
    @PostMapping("/{id}/simulate-change")
    public SimulateChangeResponse simulateChange(@PathVariable Long id, @RequestBody SimulateChangeRequest request) {
        return simulateChangeService.simulate(id, request);
    }

    @Operation(summary = "시연용 가상 변경 되돌리기",
            description = "가상 변경 전 카드와 상태로 되돌리고 가상 변경 기록·알림 기록을 지운다. 알림은 보내지 않는다.",
            security = @SecurityRequirement(name = OpenApiConfig.ADMIN_KEY))
    @PostMapping("/{id}/simulate-change/revert")
    public SimulateChangeResponse revertSimulateChange(@PathVariable Long id) {
        return simulateChangeService.revert(id);
    }
}
