package com.nf.noticeforecast.extract;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.nf.noticeforecast.notice.NoticeRepository;
import com.nf.noticeforecast.notice.NoticeTitleRow;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

class ExtractionReasonBackfillTest {

    private static final Instant T = Instant.parse("2026-11-26T00:00:00Z");

    @Test
    void 명단성_제목은_ROSTER_나머지는_IMAGE_ONLY로_채운다() {
        NoticeRepository repo = mock(NoticeRepository.class);
        when(repo.findNeedsOriginalWithoutReason()).thenReturn(List.of(
                new NoticeTitleRow(14L, null, "[한국장학재단] 2027학년도 1학기 국가장학금 1차 신청 안내", "학생지원팀", "SCHOLARSHIP", T),
                new NoticeTitleRow(13L, null, "2026학년도 동계방학 기숙사 합격자 발표", "기숙사운영팀", "GENERAL", T),
                new NoticeTitleRow(20L, null, "제47회 가대문화상 수상자 발표", "홍보팀", "GENERAL", T)));
        when(repo.backfillExtractionReason(anyLong(), any())).thenReturn(1);

        int updated = new ExtractionReasonBackfill(repo).backfill();

        assertThat(updated).isEqualTo(3);
        verify(repo).backfillExtractionReason(14L, "IMAGE_ONLY");
        verify(repo).backfillExtractionReason(13L, "ROSTER");
        verify(repo).backfillExtractionReason(20L, "ROSTER");
    }

    @Test
    void 대상이_없으면_아무것도_하지_않는다() {
        NoticeRepository repo = mock(NoticeRepository.class);
        when(repo.findNeedsOriginalWithoutReason()).thenReturn(List.of());

        assertThat(new ExtractionReasonBackfill(repo).backfill()).isZero();
        verify(repo, never()).backfillExtractionReason(anyLong(), any());
    }
}
