package com.nf.noticeforecast.forecast;

import com.nf.noticeforecast.notice.NoticeCategory;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.List;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * 매 학기 반복되는 공지 계열(CLAUDE.md 6.4). 새 공지가 어느 계열에도 붙지 않으면 그 공지를 첫 회차로 새로 만든다(11/28 결정).
 * 시드(seed)는 자동으로 묶인 계열 중 사람이 골라 이름과 기준점을 붙인 것이다(11/28 결정).
 */
@Getter
@Entity
@Table(name = "forecast_series")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ForecastSeries {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 200)
    private String name;

    @Column(length = 100)
    private String department;

    @Column(length = 20)
    private String category;

    /** 첫 회차의 정규화 제목을 띄어쓰기로 나눈 단어 */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(columnDefinition = "json")
    private List<String> titleKeywords;

    /** 예보 기준점. 시드로 고를 때 정한다. 정하기 전에는 null. enum CHECK 제약을 피하려고 문자열로 둔다 */
    @lombok.Getter(lombok.AccessLevel.NONE)
    @Column(length = 30)
    private String anchor;

    @Column(nullable = false)
    private boolean seed;

    @Column(nullable = false)
    private Instant createdAt;

    public SeriesAnchor getAnchor() {
        return anchor == null ? null : SeriesAnchor.valueOf(anchor);
    }

    /** 시드로 고를 때 이름과 기준점을 붙인다(11/28 결정). */
    public void curate(String name, SeriesAnchor anchor, boolean seed) {
        if (name != null && !name.isBlank()) {
            this.name = name.strip().length() > 200 ? name.strip().substring(0, 200) : name.strip();
        }
        this.anchor = anchor == null ? null : anchor.name();
        this.seed = seed;
    }

    /** 첫 글 부서로 정해진 계열 부서를 사람이 고친다. 비어 있으면 그대로 둔다(12/1 결정). */
    public void relabelDepartment(String department) {
        if (department == null || department.isBlank()) {
            return;
        }
        String stripped = department.strip();
        this.department = stripped.length() > 100 ? stripped.substring(0, 100) : stripped;
    }

    /** 첫 글 사이트로 정해진 계열 분류를 사람이 고친다. null이면 그대로 둔다(12/1 결정). */
    public void relabelCategory(NoticeCategory category) {
        if (category != null) {
            this.category = category.name();
        }
    }

    public static ForecastSeries startFrom(String normalizedTitle, String fallbackTitle, String department,
                                           String category, Instant now) {
        ForecastSeries series = new ForecastSeries();
        String name = normalizedTitle.isBlank() ? fallbackTitle : normalizedTitle;
        series.name = name.length() > 200 ? name.substring(0, 200) : name;
        series.department = department;
        series.category = category;
        series.titleKeywords = normalizedTitle.isBlank() ? List.of() : List.of(normalizedTitle.split(" "));
        series.createdAt = now;
        return series;
    }
}
