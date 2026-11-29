package com.nf.noticeforecast.notice;

import static org.assertj.core.api.Assertions.assertThat;

import com.nf.noticeforecast.extract.card.Card;
import com.nf.noticeforecast.extract.card.CardCondition;
import java.util.List;
import org.junit.jupiter.api.Test;

class DepartmentDirectoryTest {

    private static final List<String> OFFICIAL = List.of("경영학과", "회계학과", "컴퓨터정보공학부", "정보통신전자공학부",
            "미디어기술콘텐츠학과", "인공지능학과", "데이터사이언스학과", "공간디자인ㆍ소비자학과", "국어국문학과", "국제학부");

    @Test
    void 가운뎃점_표기가_달라도_공식_표기로_바꾼다() {
        assertThat(DepartmentDirectory.canonical("공간디자인·소비자학과", OFFICIAL)).isEqualTo("공간디자인ㆍ소비자학과");
        assertThat(DepartmentDirectory.canonical("공간디자인 소비자학과", OFFICIAL)).isEqualTo("공간디자인ㆍ소비자학과");
    }

    @Test
    void 학과_학부_꼬리가_빠진_이름은_하나로_정해질_때만_바꾼다() {
        assertThat(DepartmentDirectory.canonical("컴퓨터정보공학", OFFICIAL)).isEqualTo("컴퓨터정보공학부");
        assertThat(DepartmentDirectory.canonical("경영학", OFFICIAL)).isEqualTo("경영학과");
        assertThat(DepartmentDirectory.canonical("미디어기술콘텐츠", OFFICIAL)).isEqualTo("미디어기술콘텐츠학과");
        assertThat(DepartmentDirectory.canonical("인공지능", OFFICIAL)).isEqualTo("인공지능학과");
        // "국" 한 글자는 너무 짧고, "국어"·"국제"처럼 여러 학과가 걸리면 바꾸지 않는다.
        assertThat(DepartmentDirectory.canonical("국", OFFICIAL)).isEqualTo("국");
        assertThat(DepartmentDirectory.canonical("국어국문", OFFICIAL)).isEqualTo("국어국문학과");
    }

    @Test
    void 꼬리가_다른_표기도_어간이_하나로_맞으면_공식_이름으로_바꾼다() {
        assertThat(DepartmentDirectory.canonical("경영학전공", OFFICIAL)).isEqualTo("경영학과");
        assertThat(DepartmentDirectory.canonical("컴퓨터정보공학과", OFFICIAL)).isEqualTo("컴퓨터정보공학부");
        assertThat(DepartmentDirectory.canonical("컴퓨터정보공학전공", OFFICIAL)).isEqualTo("컴퓨터정보공학부");
        assertThat(DepartmentDirectory.canonical("정보통신전자공학", OFFICIAL)).isEqualTo("정보통신전자공학부");
    }

    @Test
    void 어간이_다른_학과에는_붙이지_않고_여러_학과가_걸리면_바꾸지_않는다() {
        List<String> social = List.of("사회학과", "사회복지학과", "가정학과", "가정학부");
        assertThat(DepartmentDirectory.canonical("사회", social)).isEqualTo("사회학과");
        assertThat(DepartmentDirectory.canonical("사회복지", social)).isEqualTo("사회복지학과");
        assertThat(DepartmentDirectory.canonical("사회복지학", social)).isEqualTo("사회복지학과");
        // 어간 "가정"이 두 학과에 걸리면 정하지 않는다.
        assertThat(DepartmentDirectory.canonical("가정학", social)).isEqualTo("가정학");
    }

    @Test
    void 목록에_없는_학과는_그대로_둔다() {
        assertThat(DepartmentDirectory.canonical("공간디자인학과", OFFICIAL)).isEqualTo("공간디자인학과");
        assertThat(DepartmentDirectory.canonical("경영대학", OFFICIAL)).isEqualTo("경영대학");
    }

    @Test
    void 카드의_학과_조건만_바꾸고_근거와_다른_조건은_그대로_둔다() {
        CardCondition dept = new CardCondition("DEPARTMENT", "IN", List.of("경영학", "컴퓨터정보공학", "경영학과"),
                "경영학, 컴퓨터정보공학 전공자", "본문");
        CardCondition grade = new CardCondition("GRADE", "IN", List.of("3"), "3학년", "본문");
        Card card = new Card("요약", true, List.of(dept, grade), List.of(), List.of(), null, "APPLY", "EVENT", null);

        Card fixed = DepartmentDirectory.canonicalize(card, OFFICIAL);

        assertThat(fixed.conditions().get(0).values()).containsExactly("경영학과", "컴퓨터정보공학부");
        assertThat(fixed.conditions().get(0).evidence()).isEqualTo("경영학, 컴퓨터정보공학 전공자");
        assertThat(fixed.conditions().get(1)).isSameAs(grade);
        assertThat(fixed.kind()).isEqualTo("APPLY");
    }

    @Test
    void 바꿀_것이_없으면_같은_카드를_돌려준다() {
        Card card = new Card("요약", true,
                List.of(new CardCondition("DEPARTMENT", "IN", List.of("경영학과"), "경영학과", "본문")),
                List.of(), List.of(), null, "APPLY", "EVENT", null);

        assertThat(DepartmentDirectory.canonicalize(card, OFFICIAL)).isSameAs(card);
    }
}
