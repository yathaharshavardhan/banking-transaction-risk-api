package com.banking.repository;

import com.banking.entity.Transaction;
import com.banking.entity.enums.TransactionStatus;
import java.time.Instant;
import java.util.Collection;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface TransactionRepository extends JpaRepository<Transaction, Long> {
    Optional<Transaction> findByReferenceId(String referenceId);

    long countBySourceAccountIdAndStatusInAndCreatedAtBetween(
            long accountId, Collection<TransactionStatus> statuses, Instant from, Instant to);

    boolean existsBySourceAccountIdAndTargetAccountIdAndStatusIn(
            long sourceId, long targetId, Collection<TransactionStatus> statuses);

    @EntityGraph(attributePaths = {"sourceAccount", "targetAccount"})
    @Query("select t from Transaction t where t.id = :id and "
            + "(t.sourceAccount.userId = :userId or (t.targetAccount.userId = :userId and t.status in :completed))")
    Optional<Transaction> findVisibleById(long id, long userId, Collection<TransactionStatus> completed);

    @EntityGraph(attributePaths = {"sourceAccount", "targetAccount"})
    @Query("select t from Transaction t where t.sourceAccount.userId = :userId "
            + "or (t.targetAccount.userId = :userId and t.status in :completed)")
    Page<Transaction> findVisibleHistory(long userId, Collection<TransactionStatus> completed, Pageable pageable);
}
