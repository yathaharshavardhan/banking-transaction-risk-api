package com.banking.service;

import com.banking.dto.request.TransferRequest;
import com.banking.dto.response.PageResponse;
import com.banking.dto.response.TransferResponse;
import com.banking.entity.Account;
import com.banking.entity.RiskAlert;
import com.banking.entity.Transaction;
import com.banking.entity.enums.AccountStatus;
import com.banking.entity.enums.RiskLevel;
import com.banking.entity.enums.TransactionStatus;
import com.banking.exception.AccountNotFoundException;
import com.banking.exception.BankingException;
import com.banking.exception.DuplicateTransactionException;
import com.banking.exception.InsufficientBalanceException;
import com.banking.repository.AccountRepository;
import com.banking.repository.IdempotencyLock;
import com.banking.repository.RiskAlertRepository;
import com.banking.repository.TransactionRepository;
import com.banking.risk.RiskAssessment;
import com.banking.risk.RiskAssessmentService;
import com.banking.risk.RiskContext;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class TransactionService {
    private static final List<TransactionStatus> COMPLETED = List.of(TransactionStatus.SUCCESS, TransactionStatus.FLAGGED);
    private static final BigDecimal MAX_BALANCE = new BigDecimal("9999999999999.99");

    private final AccountRepository accounts;
    private final TransactionRepository transactions;
    private final RiskAlertRepository alerts;
    private final IdempotencyLock idempotencyLock;
    private final RiskAssessmentService risk;
    private final Clock clock;

    public TransactionService(AccountRepository accounts, TransactionRepository transactions, RiskAlertRepository alerts,
                              IdempotencyLock idempotencyLock, RiskAssessmentService risk, Clock clock) {
        this.accounts = accounts;
        this.transactions = transactions;
        this.alerts = alerts;
        this.idempotencyLock = idempotencyLock;
        this.risk = risk;
        this.clock = clock;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public TransferResponse transfer(long userId, TransferRequest request) {
        UUID key = request.idempotencyKey() == null ? UUID.randomUUID() : request.idempotencyKey();
        idempotencyLock.acquire(key);
        String referenceId = key.toString();
        Transaction existing = transactions.findByReferenceId(referenceId).orElse(null);
        if (existing != null) {
            return replay(userId, request, existing);
        }

        long sourceId = request.sourceAccountId();
        if (!accounts.existsByIdAndUserId(sourceId, userId)) {
            throw new AccountNotFoundException();
        }
        long targetId = accounts.findIdByAccountNumber(request.receiverAccountNumber())
                .orElseThrow(AccountNotFoundException::new);
        List<Account> locked = accounts.lockForTransfer(sourceId, targetId);
        Account source = findLocked(locked, sourceId);
        if (source.getUserId() != userId) {
            throw new AccountNotFoundException();
        }
        if (sourceId == targetId) {
            throw new BankingException(HttpStatus.BAD_REQUEST, "Source and receiver must be different accounts");
        }
        Account target = findLocked(locked, targetId);
        BigDecimal amount = request.amount().setScale(2);
        validateTransfer(source, target, amount);

        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        long recentTransfers = transactions.countBySourceAccountIdAndStatusInAndCreatedAtBetween(
                sourceId, COMPLETED, now.minusSeconds(60), now);
        boolean knownBeneficiary = transactions.existsBySourceAccountIdAndTargetAccountIdAndStatusIn(
                sourceId, targetId, COMPLETED);
        RiskAssessment assessment = risk.assess(new RiskContext(amount, recentTransfers, knownBeneficiary));

        TransactionStatus status = switch (assessment.level()) {
            case LOW -> TransactionStatus.SUCCESS;
            case MEDIUM -> TransactionStatus.FLAGGED;
            case HIGH -> TransactionStatus.BLOCKED;
        };
        if (status != TransactionStatus.BLOCKED) {
            if (target.getBalance().add(amount).compareTo(MAX_BALANCE) > 0) {
                throw new BankingException(HttpStatus.UNPROCESSABLE_ENTITY, "Receiver balance would exceed its limit");
            }
            source.debit(amount);
            target.credit(amount);
        }

        Transaction transaction = transactions.save(
                new Transaction(referenceId, source, target, amount, status, request.description(), now));
        if (assessment.level() != RiskLevel.LOW) {
            alerts.save(new RiskAlert(transaction, assessment.score(), assessment.level(), assessment.reason(), now));
        }
        return response(transaction);
    }

    @Transactional(readOnly = true)
    public TransferResponse get(long userId, long id) {
        return transactions.findVisibleById(id, userId, COMPLETED).map(TransactionService::response)
                .orElseThrow(() -> new BankingException(HttpStatus.NOT_FOUND, "Transaction not found"));
    }

    @Transactional(readOnly = true)
    public PageResponse<TransferResponse> history(long userId, int page, int size) {
        var pageable = PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "createdAt", "id"));
        return PageResponse.from(transactions.findVisibleHistory(userId, COMPLETED, pageable).map(TransactionService::response));
    }

    private static Account findLocked(List<Account> locked, long accountId) {
        return locked.stream().filter(account -> account.getId() == accountId).findFirst()
                .orElseThrow(AccountNotFoundException::new);
    }

    private static void validateTransfer(Account source, Account target, BigDecimal amount) {
        if (source.getStatus() != AccountStatus.ACTIVE || target.getStatus() != AccountStatus.ACTIVE) {
            throw new BankingException(HttpStatus.UNPROCESSABLE_ENTITY, "Both accounts must be active");
        }
        if (amount.signum() <= 0) {
            throw new BankingException(HttpStatus.BAD_REQUEST, "Transfer amount must be positive");
        }
        if (source.getBalance().compareTo(amount) < 0) {
            throw new InsufficientBalanceException();
        }
    }

    private static TransferResponse replay(long userId, TransferRequest request, Transaction existing) {
        if (existing.getSourceAccount().getUserId() != userId
                || !existing.getSourceAccount().getId().equals(request.sourceAccountId())
                || !existing.getTargetAccount().getAccountNumber().equals(request.receiverAccountNumber())
                || existing.getAmount().compareTo(request.amount()) != 0
                || !Objects.equals(existing.getDescription(), request.description())) {
            throw new DuplicateTransactionException();
        }
        return response(existing);
    }

    private static TransferResponse response(Transaction transaction) {
        Account source = transaction.getSourceAccount();
        Account target = transaction.getTargetAccount();
        return new TransferResponse(transaction.getId(), transaction.getReferenceId(), source.getId(),
                source.getAccountNumber(), target.getId(), target.getAccountNumber(), transaction.getAmount(),
                "INR", transaction.getStatus(), transaction.getDescription(), transaction.getCreatedAt());
    }
}
