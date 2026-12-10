package com.banking.service;

import com.banking.dto.response.AccountResponse;
import com.banking.dto.response.PageResponse;
import com.banking.dto.response.TopUpResponse;
import com.banking.entity.Account;
import com.banking.entity.AccountTopUp;
import com.banking.entity.enums.FundingKind;
import com.banking.exception.AccountNotFoundException;
import com.banking.exception.BankingException;
import com.banking.repository.AccountRepository;
import com.banking.repository.AccountTopUpRepository;
import com.banking.repository.UserRepository;
import java.math.BigDecimal;
import java.time.Clock;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AccountService {
    private static final BigDecimal WELCOME_CREDIT = new BigDecimal("10000.00");

    private final AccountRepository accounts;
    private final AccountTopUpRepository funding;
    private final JdbcTemplate jdbc;
    private final UserRepository users;
    private final Clock clock;

    public AccountService(AccountRepository accounts, AccountTopUpRepository funding, JdbcTemplate jdbc,
                          UserRepository users, Clock clock) {
        this.accounts = accounts;
        this.funding = funding;
        this.jdbc = jdbc;
        this.users = users;
        this.clock = clock;
    }

    @Transactional
    public AccountResponse open(long userId) {
        var user = users.findById(userId).orElseThrow(() ->
                new BankingException(HttpStatus.UNAUTHORIZED, "Sign in again"));
        if (user.needsEmailVerification()) {
            throw new BankingException(HttpStatus.FORBIDDEN, "Verify your email before opening an account");
        }
        // Concurrent opens compete for one pending credit. The update rolls back with the account and receipt.
        boolean welcomeCredit = jdbc.update("""
                UPDATE users SET welcome_credit_pending = FALSE
                WHERE id = ? AND welcome_credit_pending
                  AND NOT EXISTS (SELECT 1 FROM accounts WHERE user_id = users.id)
                """, userId) == 1;
        long number = jdbc.queryForObject("select nextval('account_numbers')", Long.class);
        var now = clock.instant();
        var account = new Account("A" + number, userId, now);
        if (welcomeCredit) {
            account.credit(WELCOME_CREDIT);
        }
        Account saved = accounts.save(account);
        if (welcomeCredit) {
            funding.save(new AccountTopUp(UUID.randomUUID(), saved.getId(), WELCOME_CREDIT, saved.getBalance(), now,
                    FundingKind.WELCOME_CREDIT));
        }
        return response(saved);
    }

    @Transactional(readOnly = true)
    public List<AccountResponse> list(long userId) {
        return accounts.findAllByUserIdOrderById(userId).stream().map(AccountService::response).toList();
    }

    @Transactional(readOnly = true)
    public AccountResponse get(long userId, long accountId) {
        return accounts.findByIdAndUserId(accountId, userId).map(AccountService::response)
                .orElseThrow(AccountNotFoundException::new);
    }

    @Transactional(readOnly = true)
    public PageResponse<TopUpResponse> fundingHistory(long userId, long accountId, int page, int size) {
        if (!accounts.existsByIdAndUserId(accountId, userId)) {
            throw new AccountNotFoundException();
        }
        var pageable = PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "createdAt", "id"));
        return PageResponse.from(funding.findByAccountId(accountId, pageable).map(TopUpResponse::from));
    }

    private static AccountResponse response(Account account) {
        return new AccountResponse(account.getId(), account.getAccountNumber(), account.getBalance(),
                "INR", account.getStatus(), account.getCreatedAt());
    }
}
