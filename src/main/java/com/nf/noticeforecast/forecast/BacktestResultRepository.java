package com.nf.noticeforecast.forecast;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface BacktestResultRepository extends JpaRepository<BacktestResult, Long> {

    List<BacktestResult> findAllByOrderBySeriesIdAsc();
}
