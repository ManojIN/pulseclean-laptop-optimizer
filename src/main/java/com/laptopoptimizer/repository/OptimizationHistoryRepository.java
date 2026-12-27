package com.laptopoptimizer.repository;

import com.laptopoptimizer.domain.OptimizationHistory;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;

public interface OptimizationHistoryRepository extends JpaRepository<OptimizationHistory, Long> {

    List<OptimizationHistory> findTop50ByOrderByExecutedAtDesc();

    @Query("SELECT COALESCE(SUM(h.bytesReclaimed), 0) FROM OptimizationHistory h WHERE h.status IN (com.laptopoptimizer.domain.OperationStatus.SUCCESS, com.laptopoptimizer.domain.OperationStatus.PARTIAL)")
    long sumReclaimedBytes();

    @Query("SELECT COALESCE(SUM(h.filesDeleted), 0) FROM OptimizationHistory h WHERE h.status IN (com.laptopoptimizer.domain.OperationStatus.SUCCESS, com.laptopoptimizer.domain.OperationStatus.PARTIAL)")
    long sumFilesDeleted();

    @Query("SELECT COUNT(h) FROM OptimizationHistory h WHERE h.operationType = com.laptopoptimizer.domain.OperationType.TURBO_BOOST")
    long countTurboBoosts();
}
