package com.nf.noticeforecast.internal.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

/** 과거 공지 일괄 수집 요청 본문(선택, 11/30). 본문 없이 부르면 학사일정·학교 공지·컴퓨터정보공학부를 모은다. */
public record BackfillRequest(
        @Schema(description = "과거 목록을 모을 학과 사이트 이름(GET /departments의 이름). 주면 이 학과들만 모으고 학사일정·학교 공지는 건너뛴다",
                example = "[\"경영학과\", \"공간디자인ㆍ소비자학과\"]") List<String> departments
) {
}
