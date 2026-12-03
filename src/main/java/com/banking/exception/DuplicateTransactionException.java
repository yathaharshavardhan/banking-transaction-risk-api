package com.banking.exception;

import org.springframework.http.HttpStatus;

public class DuplicateTransactionException extends BankingException {
    public DuplicateTransactionException() {
        super(HttpStatus.CONFLICT, "Idempotency key is already associated with another request");
    }
}
