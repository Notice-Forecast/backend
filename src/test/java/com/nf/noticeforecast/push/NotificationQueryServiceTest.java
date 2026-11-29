package com.nf.noticeforecast.push;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.nf.noticeforecast.device.Device;
import com.nf.noticeforecast.device.EnrollmentStatus;
import com.nf.noticeforecast.notice.NoticeRepository;
import com.nf.noticeforecast.notice.NoticeSource;
import com.nf.noticeforecast.notice.NoticeSourceRepository;
import com.nf.noticeforecast.notice.SourceKind;
import com.nf.noticeforecast.push.dto.NotificationListResponse;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

class NotificationQueryServiceTest {

    private static final Instant NOW = Instant.parse("2026-11-29T07:00:00Z");
    private static final Instant SEVEN_DAYS_AGO = Instant.parse("2026-11-22T07:00:00Z");

    private final PushLogRepository pushLogRepository = mock(PushLogRepository.class);
    private final NoticeRepository noticeRepository = mock(NoticeRepository.class);
    private final NoticeSourceRepository noticeSourceRepository = mock(NoticeSourceRepository.class);
    private final NotificationQueryService service = new NotificationQueryService(
            pushLogRepository, noticeRepository, noticeSourceRepository, Clock.fixed(NOW, ZoneOffset.UTC));

    @Test
    void 최근_7일_알림_목록과_기기_노출_사이트_기준_새_공지_수를_돌려준다() {
        Device device = device("device-1", "컴퓨터정보공학부", List.of("공간디자인·소비자학과"));
        NoticeSource univ = source(1L, "가톨릭대학교", SourceKind.UNIVERSITY);
        NoticeSource major = source(2L, "컴퓨터정보공학부", SourceKind.DEPARTMENT);
        NoticeSource extra = source(3L, "공간디자인ㆍ소비자학과", SourceKind.DEPARTMENT);
        NoticeSource other = source(4L, "경영학과", SourceKind.DEPARTMENT);
        when(noticeSourceRepository.findAll()).thenReturn(List.of(univ, major, extra, other));
        when(noticeRepository.countVisiblePostedSince(List.of(1L, 2L, 3L), SEVEN_DAYS_AGO)).thenReturn(42L);

        PushLog log1 = PushLog.of("device-1", PushType.DEADLINE, 1024L, null, 0,
                "계절학기 수강신청 내일 17:00 마감", "신청 예정으로 둔 공지예요.", false,
                Instant.parse("2026-11-29T01:00:00Z"));
        ReflectionTestUtils.setField(log1, "id", 101L);
        PushLog legacyLog = PushLog.of("device-1", PushType.SERIES_POSTED, null, 11L, 0,
                Instant.parse("2026-11-28T00:00:00Z"));
        ReflectionTestUtils.setField(legacyLog, "id", 100L);
        when(pushLogRepository.findAllByDeviceIdAndSimulatedFalseAndSentAtGreaterThanEqualOrderBySentAtDescIdDesc(
                "device-1", SEVEN_DAYS_AGO)).thenReturn(List.of(log1, legacyLog));

        NotificationListResponse response = service.recent(device);

        assertThat(response.sentLastWeek()).isEqualTo(2);
        assertThat(response.newNoticesLastWeek()).isEqualTo(42L);
        assertThat(response.items()).hasSize(2);

        NotificationListResponse.Item first = response.items().get(0);
        assertThat(first.id()).isEqualTo(101L);
        assertThat(first.type()).isEqualTo(PushType.DEADLINE);
        assertThat(first.noticeId()).isEqualTo(1024L);
        assertThat(first.title()).isEqualTo("계절학기 수강신청 내일 17:00 마감");
        assertThat(first.body()).isEqualTo("신청 예정으로 둔 공지예요.");
        assertThat(first.sentAt().toString()).isEqualTo("2026-11-29T10:00+09:00");

        NotificationListResponse.Item second = response.items().get(1);
        assertThat(second.id()).isEqualTo(100L);
        assertThat(second.type()).isEqualTo(PushType.SERIES_POSTED);
        assertThat(second.noticeId()).isNull();
        assertThat(second.title()).isNull();
        assertThat(second.body()).isNull();
    }

    @Test
    void 학과_설정이_없는_기기는_본교_공지만_센다() {
        Device device = device("device-2", null, List.of());
        NoticeSource univ = source(1L, "가톨릭대학교", SourceKind.UNIVERSITY);
        NoticeSource dept = source(2L, "컴퓨터정보공학부", SourceKind.DEPARTMENT);
        when(noticeSourceRepository.findAll()).thenReturn(List.of(univ, dept));
        when(pushLogRepository.findAllByDeviceIdAndSimulatedFalseAndSentAtGreaterThanEqualOrderBySentAtDescIdDesc(
                eq("device-2"), eq(SEVEN_DAYS_AGO))).thenReturn(List.of());
        when(noticeRepository.countVisiblePostedSince(List.of(1L), SEVEN_DAYS_AGO)).thenReturn(15L);

        NotificationListResponse response = service.recent(device);

        assertThat(response.sentLastWeek()).isZero();
        assertThat(response.newNoticesLastWeek()).isEqualTo(15L);
        assertThat(response.items()).isEmpty();
    }

    @Test
    void 보이는_사이트가_없으면_공지_수를_조회하지_않고_0을_돌려준다() {
        Device device = device("device-3", null, List.of());
        when(noticeSourceRepository.findAll()).thenReturn(List.of());
        when(pushLogRepository.findAllByDeviceIdAndSimulatedFalseAndSentAtGreaterThanEqualOrderBySentAtDescIdDesc(
                eq("device-3"), eq(SEVEN_DAYS_AGO))).thenReturn(List.of());

        NotificationListResponse response = service.recent(device);

        assertThat(response.newNoticesLastWeek()).isZero();
        verify(noticeRepository, never()).countVisiblePostedSince(any(), any());
    }

    private static Device device(String id, String department, List<String> extraDepartments) {
        Device device = Device.register("ABCD-EFGH", NOW);
        ReflectionTestUtils.setField(device, "id", id);
        if (department != null) {
            device.updateMatchFilter(department, extraDepartments, 3, EnrollmentStatus.ENROLLED);
        }
        return device;
    }

    private static NoticeSource source(Long id, String name, SourceKind kind) {
        NoticeSource source = NoticeSource.of(name, "https://example.catholic.ac.kr", "/notice.do", kind);
        ReflectionTestUtils.setField(source, "id", id);
        return source;
    }
}
