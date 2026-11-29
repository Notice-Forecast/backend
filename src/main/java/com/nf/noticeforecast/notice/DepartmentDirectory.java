package com.nf.noticeforecast.notice;

import com.nf.noticeforecast.extract.card.Card;
import com.nf.noticeforecast.extract.card.CardCondition;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * 공식 학과 이름(수집하는 학과 사이트 이름, GET /departments와 같음)과 카드의 학과 조건 값을 맞춘다(11/29).
 * AI가 공지에 적힌 대로 "컴퓨터정보공학", "공간디자인·소비자학과"처럼 쓰면 프론트·서버 판정에서 학생의 학과와 이름이 달라
 * 해당 학생에게 공지가 숨겨진다. 그래서 학과 조건 값은 공식 이름으로 바꿔 저장한다. 공식 목록에 없는 이름(대학원 학과 등)은 그대로 둔다.
 */
@Component
@RequiredArgsConstructor
public class DepartmentDirectory {

    /** 학과 이름 끝의 꼬리. 긴 것부터 하나만 뗀다. */
    static final List<String> SUFFIXES = List.of("학과", "학부", "전공", "과", "부");
    static final int MIN_STEM_LENGTH = 2;

    private final NoticeSourceRepository sourceRepository;

    public List<String> officialNames() {
        return sourceRepository.findAllByEnabledTrueOrderByIdAsc().stream()
                .filter(source -> source.getKind() == SourceKind.DEPARTMENT)
                .map(NoticeSource::getName)
                .toList();
    }

    /**
     * 공식 이름 하나로 정할 수 있으면 그 이름, 아니면 원래 값.
     * <ul>
     *   <li>가운뎃점·공백을 뺀 이름이 같으면 공식 표기로 바꾼다.</li>
     *   <li>아니면 양쪽의 어간(stem)을 비교한다. 어간이 같은 공식 이름이 하나뿐일 때만 바꾼다. 예: "컴퓨터정보공학", "컴퓨터정보공학과",
     *   "컴퓨터정보공학전공" → "컴퓨터정보공학부", "경영학"·"경영학전공" → "경영학과". "사회"는 "사회학과"와만 어간이 같고
     *   "사회복지학과"와는 다르다.</li>
     * </ul>
     */
    public static String canonical(String value, List<String> officialNames) {
        if (value == null) {
            return null;
        }
        String key = DepartmentNames.normalize(value);
        String stem = stem(key);
        String stemMatch = null;
        int stemMatches = 0;
        for (String official : officialNames) {
            String officialKey = DepartmentNames.normalize(official);
            if (officialKey.equals(key)) {
                return official;
            }
            if (stem.length() >= MIN_STEM_LENGTH && stem.equals(stem(officialKey))) {
                stemMatch = official;
                stemMatches++;
            }
        }
        return stemMatches == 1 ? stemMatch : value;
    }

    /** 꼬리(학과·학부·전공·과·부)를 하나 떼고, 끝에 "학"이 남으면 그것도 뗀다. 예: "경영학과" → "경영", "컴퓨터정보공학부" → "컴퓨터정보공". */
    static String stem(String normalizedName) {
        String stem = normalizedName;
        for (String suffix : SUFFIXES) {
            if (stem.endsWith(suffix) && stem.length() > suffix.length() + 1) {
                stem = stem.substring(0, stem.length() - suffix.length());
                break;
            }
        }
        if (stem.endsWith("학") && stem.length() > 2) {
            stem = stem.substring(0, stem.length() - 1);
        }
        return stem;
    }

    /** 카드의 학과 조건 값을 공식 이름으로 바꾼다. 바뀐 것이 없으면 같은 카드를 돌려준다. */
    public static Card canonicalize(Card card, List<String> officialNames) {
        if (card == null || officialNames.isEmpty()) {
            return card;
        }
        boolean changed = false;
        List<CardCondition> conditions = new ArrayList<>();
        for (CardCondition condition : card.conditions()) {
            if (condition == null || !"DEPARTMENT".equals(condition.field())) {
                conditions.add(condition);
                continue;
            }
            Set<String> values = new LinkedHashSet<>();
            condition.values().forEach(value -> values.add(canonical(value, officialNames)));
            List<String> mapped = List.copyOf(values);
            if (!mapped.equals(condition.values())) {
                changed = true;
                conditions.add(new CardCondition(condition.field(), condition.op(), mapped, condition.evidence(),
                        condition.evidenceSource()));
            } else {
                conditions.add(condition);
            }
        }
        return changed ? card.withConditions(conditions) : card;
    }
}
