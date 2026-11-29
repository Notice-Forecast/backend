package com.nf.noticeforecast.config;

import static org.assertj.core.api.Assertions.assertThat;

import com.nf.noticeforecast.forecast.dto.BacktestResponse;
import com.nf.noticeforecast.forecast.dto.ForecastDetailResponse;
import com.nf.noticeforecast.metrics.MetricsResponse;
import com.nf.noticeforecast.notice.dto.NoticeDetailResponse;
import com.nf.noticeforecast.push.dto.NotificationListResponse;
import io.swagger.v3.core.converter.ModelConverters;
import io.swagger.v3.oas.models.media.Schema;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** 이름이 같은 중첩 record가 Swagger에서 하나로 덮이지 않게 한다(프론트가 이 문서로 타입을 만든다). */
class OpenApiSchemaNameTest {

    @SuppressWarnings("rawtypes")
    private static Map<String, Schema> schemasOf(Class<?>... types) {
        Map<String, Schema> all = new HashMap<>();
        for (Class<?> type : types) {
            all.putAll(ModelConverters.getInstance().readAll(type));
        }
        return all;
    }

    @Test
    void 같은_이름의_중첩_응답_타입이_서로_다른_스키마로_나온다() {
        var schemas = schemasOf(NoticeDetailResponse.class, MetricsResponse.class, NotificationListResponse.class,
                BacktestResponse.class, ForecastDetailResponse.class);

        assertThat(schemas.get("NoticeExtraction").getProperties()).containsKeys("status", "model", "readAttachments");
        assertThat(schemas.get("Extraction").getProperties()).containsKeys("deadline", "target");
        assertThat(schemas.get("NotificationItem").getProperties()).containsKeys("type", "noticeId", "sentAt");
        assertThat(schemas.get("Item").getProperties()).containsKeys("seriesId", "predictedFrom", "result");
        assertThat(schemas.get("ForecastPastRound").getProperties()).containsKeys("term", "postedAt", "noticeId");
        assertThat(schemas.get("PastRound").getProperties()).containsKeys("noticeId", "title", "postedAt");
    }
}
