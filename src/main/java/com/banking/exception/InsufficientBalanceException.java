package com.banking.exception;

import org.springframework.http.HttpStatus;

public class InsufficientBalanceException extends BankingException {
    public InsufficientBalanceException() {
        super(HttpStatus.UNPROCESSABLE_ENTITY, "Insufficient balance");
    }
}
