package com.banking.service;

import com.banking.dto.request.TopUpRequest;
import com.banking.dto.response.PageResponse;
import com.banking.dto.response.TopUpResponse;
import com.banking.entity.Account;
import com.banking.entity.AccountTopUp;
import com.banking.entity.enums.AccountStatus;
import com.banking.exception.AccountNotFoundException;
import com.banking.exception.BankingException;
import com.banking.exception.DuplicateTransactionException;
import com.banking.repository.AccountRepository;
import com.banking.repository.AccountTopUpRepository;
import com.banking.repository.IdempotencyLock;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.temporal.ChronoUnit;
import org.springframework.context.annotation.Profile;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@Profile("demo")
public class TopUpService {
    private final AccountRepository accounts;
    private final AccountTopUpRepository topUps;
    private final IdempotencyLock idempotencyLock;
    private final Clock clock;

    public TopUpService(AccountRepository accounts, AccountTopUpRepository topUps, IdempotencyLock idempotencyLock,
                        Clock clock) {
        this.accounts = accounts;
        this.topUps = topUps;
        this.idempotencyLock = idempotencyLock;
        this.clock = clock;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public TopUpResponse topUp(long userId, long accountId, TopUpRequest request) {
        requireOwnership(userId, accountId);
        idempotencyLock.acquireTopUp(request.idempotencyKey());

        BigDecimal amount = request.amount().setScale(2);
        var existing = topUps.findByReferenceId(request.idempotencyKey());
        if (existing.isPresent()) {
            AccountTopUp entry = existing.get();
            if (entry.getAccountId() != accountId || entry.getAmount().compareTo(amount) != 0) {
                throw new DuplicateTransactionException();
            }
            return response(entry);
        }

        Account account = accounts.lockOwnedAccount(accountId, userId).orElseThrow(AccountNotFoundException::new);
        if (account.getStatus() != AccountStatus.ACTIVE) {
            throw new BankingException(HttpStatus.UNPROCESSABLE_ENTITY, "Account must be active");
        }
        if (!account.canCredit(amount)) {
            throw new BankingException(HttpStatus.UNPROCESSABLE_ENTITY, "Account balance would exceed its limit");
        }
        account.credit(amount);
        var entry = new AccountTopUp(request.idempotencyKey(), accountId, amount, account.getBalance(),
                clock.instant().truncatedTo(ChronoUnit.MICROS));
        return response(topUps.save(entry));
    }

    @Transactional(readOnly = true)
    public PageResponse<TopUpResponse> history(long userId, long accountId, int page, int size) {
        requireOwnership(userId, accountId);
        var pageable = PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "createdAt", "id"));
        return PageResponse.from(topUps.findByAccountId(accountId, pageable).map(TopUpService::response));
    }

    private void requireOwnership(long userId, long accountId) {
        if (!accounts.existsByIdAndUserId(accountId, userId)) {
            throw new AccountNotFoundException();
        }
    }

    private static TopUpResponse response(AccountTopUp entry) {
        return new TopUpResponse(entry.getId(), entry.getReferenceId(), entry.getAccountId(), entry.getAmount(),
                entry.getBalanceAfter(), "INR", entry.getCreatedAt());
    }
}
