package com.nf.noticeforecast.extract;

import com.nf.noticeforecast.notice.NoticeRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/**
 * extraction_model 열 도입 전에 만든 기존 카드(운영 기준 모두 claude-haiku-5-5, 11/27·11/29 결정)에
 * 모델 이름을 한 번 채운다. 이미 값이 있는 행과 원문 확인 필요·추출 전 공지는 건드리지 않는다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ExtractionModelBackfill implements ApplicationRunner {

    static final String LEGACY_MODEL = "claude-haiku-5-5";

    private final NoticeRepository noticeRepository;

    @Override
    public void run(ApplicationArguments args) {
        try {
            int updated = noticeRepository.backfillExtractionModel(LEGACY_MODEL);
            log.info("extraction model backfill updated {} notices (model={})", updated, LEGACY_MODEL);
        } catch (RuntimeException e) {
            log.warn("extraction model backfill failed: {}", e.toString());
        }
    }
}
