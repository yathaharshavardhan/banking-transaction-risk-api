package com.banking.service;

import com.banking.dto.response.AccountResponse;
import com.banking.entity.Account;
import com.banking.exception.AccountNotFoundException;
import com.banking.repository.AccountRepository;
import java.time.Clock;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AccountService {
    private final AccountRepository accounts;
    private final JdbcTemplate jdbc;
    private final Clock clock;

    public AccountService(AccountRepository accounts, JdbcTemplate jdbc, Clock clock) {
        this.accounts = accounts;
        this.jdbc = jdbc;
        this.clock = clock;
    }

    @Transactional
    public AccountResponse open(long userId) {
        long number = jdbc.queryForObject("select nextval('account_numbers')", Long.class);
        return response(accounts.save(new Account("A" + number, userId, clock.instant())));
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

    private static AccountResponse response(Account account) {
        return new AccountResponse(account.getId(), account.getAccountNumber(), account.getBalance(),
                "INR", account.getStatus(), account.getCreatedAt());
    }
}
