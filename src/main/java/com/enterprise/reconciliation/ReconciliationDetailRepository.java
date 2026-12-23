package com.enterprise.reconciliation;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;

public interface ReconciliationDetailRepository extends JpaRepository<ReconciliationDetail, Long> {

    List<ReconciliationDetail> findByReconciliationRecordId(Long recordId);
    List<ReconciliationDetail> findByReconciliationRecordIdAndDiscrepancyType(Long recordId, String discrepancyType);
    List<ReconciliationDetail> findByReconciliationRecordIdAndRepairStatus(Long recordId, String repairStatus);

    @Query("SELECT d FROM ReconciliationDetail d WHERE d.repairStatus = 'PENDING'")
    List<ReconciliationDetail> findAllPendingRepairs();

    /**
     * Guards against duplicate realtime discrepancies for the same transaction.
     * If a realtime check already wrote a detail in the last hour, we skip
     * writing another. Nightly runs are unaffected (they write fresh details).
     */
    @Query("""
        SELECT COUNT(d) > 0 FROM ReconciliationDetail d
         WHERE d.transactionId = :transactionId
           AND d.tenantId = :tenantId
           AND d.createdAt > :since
    """)
    boolean existsRecentByTransactionId(@Param("transactionId") Long transactionId,
                                        @Param("tenantId") Long tenantId,
                                        @Param("since") LocalDateTime since);
}