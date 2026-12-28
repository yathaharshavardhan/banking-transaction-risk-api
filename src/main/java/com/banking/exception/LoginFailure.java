package com.banking.exception;

import org.springframework.http.HttpStatus;

public class LoginFailure extends BankingException {
    private final long retryAfterSeconds;

    public LoginFailure() {
        super(HttpStatus.UNAUTHORIZED, "Invalid email or password");
        retryAfterSeconds = 0;
    }

    public LoginFailure(long seconds) {
        super(HttpStatus.TOO_MANY_REQUESTS, "Too many failed sign-in attempts. Try again in " + seconds + " seconds.");
        retryAfterSeconds = seconds;
    }

    public long getRetryAfterSeconds() {
        return retryAfterSeconds;
    }
}
