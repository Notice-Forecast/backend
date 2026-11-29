package com.nf.noticeforecast.push;

import java.time.Instant;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.transaction.annotation.Transactional;

public interface PushLogRepository extends JpaRepository<PushLog, Long> {

    boolean existsByDeviceIdAndTypeAndNoticeIdAndSeriesIdAndRevision(String deviceId, String type, long noticeId,
                                                                     long seriesId, int revision);

    boolean existsByDeviceIdAndTypeAndNoticeId(String deviceId, String type, long noticeId);

    List<PushLog> findAllByDeviceIdAndSimulatedFalseAndSentAtGreaterThanEqualOrderBySentAtDescIdDesc(
            String deviceId, Instant since);

    @Transactional
    @Modifying
    @Query("delete from PushLog p where p.deviceId = :deviceId")
    void deleteAllByDeviceId(String deviceId);

    @Transactional
    @Modifying
    @Query("delete from PushLog p where p.noticeId = :noticeId and p.simulated = true")
    void deleteAllByNoticeIdAndSimulatedTrue(long noticeId);
}
