package com.nf.noticeforecast.extract;

import com.nf.noticeforecast.crawl.PersonalInfoMasker;
import com.nf.noticeforecast.notice.ExtractionReason;
import com.nf.noticeforecast.notice.NoticeRepository;
import com.nf.noticeforecast.notice.NoticeTitleRow;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/**
 * extraction_reason 열 도입(11/27 1bb414e) 전에 크롤러가 NEEDS_ORIGINAL로 저장해 사유가 비어 있는
 * 초기 공지의 사유를 앱 시작 시 한 번 채운다(CLAUDE.md 17.2 #9, 11/29 결정).
 * 명단성 제목이면 ROSTER, 나머지는 IMAGE_ONLY로 채우고, 대상이 없으면 아무것도 하지 않는다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ExtractionReasonBackfill implements ApplicationRunner {

    private final NoticeRepository noticeRepository;
    private final PersonalInfoMasker masker = new PersonalInfoMasker();

    @Override
    public void run(ApplicationArguments args) {
        try {
            int updated = backfill();
            log.info("extraction reason backfill updated {} notices", updated);
        } catch (RuntimeException e) {
            log.warn("extraction reason backfill failed: {}", e.toString());
        }
    }

    int backfill() {
        List<NoticeTitleRow> rows = noticeRepository.findNeedsOriginalWithoutReason();
        if (rows.isEmpty()) {
            return 0;
        }
        int updated = 0;
        for (NoticeTitleRow row : rows) {
            ExtractionReason reason = row.title() != null && masker.isRosterTitle(row.title())
                    ? ExtractionReason.ROSTER
                    : ExtractionReason.IMAGE_ONLY;
            updated += noticeRepository.backfillExtractionReason(row.id(), reason.name());
        }
        return updated;
    }
}
