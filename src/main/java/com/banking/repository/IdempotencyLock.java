package com.banking.repository;

import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class IdempotencyLock {
    private final JdbcTemplate jdbc;

    public IdempotencyLock(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void acquire(UUID key) {
        // Coordinate retries across app instances before acquiring the account row locks.
        jdbc.query("select pg_advisory_xact_lock(hashtextextended(?, 0))",
                (RowCallbackHandler) row -> {}, "banking.transfer:" + key);
    }
}
