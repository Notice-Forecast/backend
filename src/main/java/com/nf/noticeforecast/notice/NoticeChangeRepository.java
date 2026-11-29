package com.nf.noticeforecast.notice;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.transaction.annotation.Transactional;

public interface NoticeChangeRepository extends JpaRepository<NoticeChange, Long> {

    List<NoticeChange> findAllByNoticeIdOrderByRevisionDescIdAsc(Long noticeId);

    @Transactional
    @Modifying
    @Query("delete from NoticeChange c where c.noticeId = :noticeId and c.simulated = true")
    void deleteAllByNoticeIdAndSimulatedTrue(Long noticeId);
}
