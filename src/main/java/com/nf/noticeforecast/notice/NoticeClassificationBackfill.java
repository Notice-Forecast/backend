package com.nf.noticeforecast.notice;

import java.util.Objects;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/**
 * 앱이 뜰 때 목록에 나오는 공지의 종류·분류·닫히는 시각을 지금 규칙(NoticeClassifier)으로 다시 계산해 채운다(CLAUDE.md 16장).
 * 11/29에 열을 더하기 전에 저장된 공지를 채우고, 규칙이 바뀌어도 배포만 하면 맞춰지게 하려는 것이다. 값이 바뀐 공지만 고친다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class NoticeClassificationBackfill implements ApplicationRunner {

    private final NoticeRepository noticeRepository;

    @Override
    public void run(ApplicationArguments args) {
        try {
            int updated = 0;
            for (NoticeClassRow row : noticeRepository.findClassRows()) {
                NoticeClassifier.Classification c = NoticeClassifier.classify(row.title(), row.card(), row.postedAt(),
                        row.deadlineAt(), row.deadlineAllDay());
                if (!Objects.equals(row.kind(), c.kind()) || !Objects.equals(row.topic(), c.topic())
                        || !Objects.equals(row.closesAt(), c.closesAt())) {
                    updated += noticeRepository.updateClassification(row.id(), c.kind(), c.topic(), c.closesAt());
                }
            }
            log.info("notice classification backfill updated {} notices", updated);
        } catch (RuntimeException e) {
            log.warn("notice classification backfill failed: {}", e.toString());
        }
    }
}
