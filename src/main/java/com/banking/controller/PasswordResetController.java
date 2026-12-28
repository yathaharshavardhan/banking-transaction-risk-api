package com.banking.controller;

import com.banking.exception.BankingException;
import com.banking.service.PasswordResetService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@ConditionalOnProperty(name = "banking.password-reset.enabled", havingValue = "true")
public class PasswordResetController {
    private static final Logger log = LoggerFactory.getLogger(PasswordResetController.class);
    private final PasswordResetService resets;
    private final ThreadPoolTaskExecutor resetMailExecutor;

    public PasswordResetController(PasswordResetService resets, ThreadPoolTaskExecutor resetMailExecutor) {
        this.resets = resets;
        this.resetMailExecutor = resetMailExecutor;
    }

    @Bean
    static ThreadPoolTaskExecutor resetMailExecutor() {
        var executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(2);
        executor.setMaxPoolSize(2);
        executor.setQueueCapacity(50);
        executor.setThreadNamePrefix("reset-email-");
        return executor;
    }

    @PostMapping("/api/auth/forgot-password")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public Result forgot(@Valid @RequestBody ForgotRequest request) {
        // Keep account lookup, throttling and SMTP latency out of the public response.
        try {
            resetMailExecutor.execute(() -> {
                try {
                    resets.request(request.email());
                } catch (RuntimeException failure) {
                    log.warn("Password reset email delivery failed ({})", failure.getClass().getSimpleName());
                }
            });
        } catch (TaskRejectedException busy) {
            throw new BankingException(HttpStatus.SERVICE_UNAVAILABLE, "Please try again shortly");
        }
        return new Result("If this address is registered, a password reset link will arrive shortly.");
    }

    @PostMapping("/api/auth/reset-password")
    public Result reset(@Valid @RequestBody ResetRequest request) {
        resets.reset(request.token(), request.password());
        return new Result("Password updated. Sign in again on each device.");
    }

    public record ForgotRequest(@NotBlank @Email @Size(max = 150) String email) {}
    public record ResetRequest(
            @NotBlank @Pattern(regexp = "[A-Za-z0-9_-]{43}", message = "must be a valid reset token") String token,
            @NotBlank @Size(min = 8, max = 72) String password) {}
    public record Result(String message) {}
}
