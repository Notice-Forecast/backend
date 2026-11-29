package com.nf.noticeforecast.notice;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class DisplayTitlesTest {

    @Test
    void 맨_앞_대괄호가_게시_부서와_같을_때만_지운다() {
        assertThat(DisplayTitles.clean("[학생지원팀][한국장학재단] 국가장학금 1차 신청 안내", "학생지원팀"))
                .isEqualTo("[한국장학재단] 국가장학금 1차 신청 안내");
        assertThat(DisplayTitles.clean("[총학생회] 2027학년도 총학생회장단 선거", "학생지원팀"))
                .isEqualTo("[총학생회] 2027학년도 총학생회장단 선거");
        assertThat(DisplayTitles.clean("[중요] 졸업시험 신청", "컴퓨터정보공학부")).isEqualTo("[중요] 졸업시험 신청");
        assertThat(DisplayTitles.clean("[공간디자인·소비자학과] 안내", "공간디자인ㆍ소비자학과")).isEqualTo("안내");
        assertThat(DisplayTitles.clean("[학생지원팀] 안내", null)).isEqualTo("[학생지원팀] 안내");
    }

    @Test
    void 끝의_중국어_번역을_지운다() {
        assertThat(DisplayTitles.clean("[기숙사운영센터] 2027학년도 1학기 프란치스코관 모집공고 2027学年度第1学期方济各馆招生公告",
                "기숙사운영센터")).isEqualTo("2027학년도 1학기 프란치스코관 모집공고");
        assertThat(DisplayTitles.clean("동계 기숙사 모집 (~12/5) 2026学年寒假宿舍招生", null))
                .isEqualTo("동계 기숙사 모집 (~12/5)");
    }

    @Test
    void 한글이_남지_않거나_번역이_아니면_그대로_둔다() {
        assertThat(DisplayTitles.clean("方济各馆招生公告", null)).isEqualTo("方济各馆招生公告");
        assertThat(DisplayTitles.clean("장학금 신청 안내 (~2026.12.16.)", null)).isEqualTo("장학금 신청 안내 (~2026.12.16.)");
        assertThat(DisplayTitles.clean("AI:VERSE 개최", null)).isEqualTo("AI:VERSE 개최");
    }
}
