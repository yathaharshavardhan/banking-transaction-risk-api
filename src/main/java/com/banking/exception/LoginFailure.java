package com.banking.exception;

import org.springframework.http.HttpStatus;

public class LoginFailure extends BankingException {
    private final long retryAfterSeconds;

    public LoginFailure() {
        this(HttpStatus.UNAUTHORIZED, "Invalid email or password");
    }

    private LoginFailure(HttpStatus status, String message) {
        super(status, message);
        retryAfterSeconds = 0;
    }

    public LoginFailure(long seconds) {
        super(HttpStatus.TOO_MANY_REQUESTS, "Too many failed sign-in attempts. Try again in " + seconds + " seconds.");
        retryAfterSeconds = seconds;
    }

    public LoginFailure forPasswordChange() {
        return retryAfterSeconds > 0 ? this : new LoginFailure(HttpStatus.BAD_REQUEST, "Your current password is incorrect.");
    }

    public long getRetryAfterSeconds() {
        return retryAfterSeconds;
    }
}
