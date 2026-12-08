package com.banking.repository;

import com.banking.entity.AccountTopUp;
import com.banking.entity.enums.FundingKind;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AccountTopUpRepository extends JpaRepository<AccountTopUp, Long> {
    Optional<AccountTopUp> findByReferenceId(UUID referenceId);
    Page<AccountTopUp> findByAccountId(long accountId, Pageable pageable);
    Page<AccountTopUp> findByAccountIdAndKind(long accountId, FundingKind kind, Pageable pageable);
}
