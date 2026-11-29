package com.nf.noticeforecast.extract;

import com.nf.noticeforecast.extract.card.Card;
import com.nf.noticeforecast.notice.DepartmentDirectory;
import com.nf.noticeforecast.notice.NoticeCardRow;
import com.nf.noticeforecast.notice.NoticeRepository;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 앱이 뜰 때 저장된 카드의 학과 조건 값을 공식 학과 이름으로 맞춘다(11/29). LLM을 부르지 않는다.
 * 예전 프롬프트는 학과를 공지에 적힌 대로("컴퓨터정보공학", "공간디자인·소비자학과") 써서 학생 학과와 이름이 맞지 않았다.
 * 값이 바뀌는 카드만, 읽은 뒤 카드가 그대로일 때만 고친다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class CardDepartmentBackfill implements ApplicationRunner {

    private final NoticeRepository noticeRepository;
    private final DepartmentDirectory departmentDirectory;
    private final TransactionTemplate transactionTemplate;

    @Override
    public void run(ApplicationArguments args) {
        try {
            int updated = backfill(departmentDirectory.officialNames());
            log.info("card department backfill updated {} cards", updated);
        } catch (RuntimeException e) {
            log.warn("card department backfill failed: {}", e.toString());
        }
    }

    int backfill(List<String> officialNames) {
        if (officialNames.isEmpty()) {
            return 0;
        }
        int updated = 0;
        for (NoticeCardRow row : noticeRepository.findCardRowsPostedSince(Instant.EPOCH)) {
            Card fixed = DepartmentDirectory.canonicalize(row.card(), officialNames);
            if (fixed == row.card()) {
                continue;
            }
            Boolean saved = transactionTemplate.execute(status -> noticeRepository.findById(row.id())
                    .filter(fresh -> Objects.equals(fresh.getCard(), row.card()))
                    .map(fresh -> {
                        fresh.rewriteCard(fixed, Instant.now());
                        noticeRepository.save(fresh);
                        return true;
                    })
                    .orElse(false));
            if (Boolean.TRUE.equals(saved)) {
                updated++;
            }
        }
        return updated;
    }
}
