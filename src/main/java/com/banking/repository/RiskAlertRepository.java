package com.banking.repository;

import com.banking.entity.RiskAlert;
import jakarta.persistence.LockModeType;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

public interface RiskAlertRepository extends JpaRepository<RiskAlert, Long> {
    @EntityGraph(attributePaths = "transaction")
    Page<RiskAlert> findAll(Pageable pageable);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from RiskAlert a where a.id = :id")
    Optional<RiskAlert> lockById(long id);
}
