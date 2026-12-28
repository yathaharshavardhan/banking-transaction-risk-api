package com.banking.controller;

import io.swagger.v3.oas.annotations.Hidden;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@Hidden
@RestController
public class WebAppController {
    private final Environment environment;
    private final boolean emailVerification;
    private final boolean verificationInbox;
    private final boolean passwordReset;

    public WebAppController(Environment environment,
                            @Value("${banking.email-verification.enabled}") boolean emailVerification,
                            @Value("${banking.email-verification.capture}") boolean verificationInbox,
                            @Value("${banking.password-reset.enabled}") boolean passwordReset) {
        this.environment = environment;
        this.emailVerification = emailVerification;
        this.verificationInbox = verificationInbox;
        this.passwordReset = passwordReset;
    }

    @GetMapping("/app/config")
    public WebAppConfig config() {
        return new WebAppConfig(environment.matchesProfiles("demo"), emailVerification,
                emailVerification && verificationInbox, passwordReset);
    }

    public record WebAppConfig(boolean demoFunding, boolean emailVerification, boolean verificationInbox,
                               boolean passwordReset) {}
}
