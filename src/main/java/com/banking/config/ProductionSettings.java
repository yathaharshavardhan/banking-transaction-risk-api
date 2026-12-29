package com.banking.config;

import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

@Component
@Profile("production")
public class ProductionSettings {
    public ProductionSettings(Environment env) {
        if (env.matchesProfiles("demo", "staging") || env.getProperty("banking.email-verification.capture", Boolean.class, false)) {
            throw new IllegalStateException("Production cannot enable demo accounts, top-ups or the verification inbox");
        }
        if (!env.getRequiredProperty("banking.email-verification.enabled", Boolean.class)
                || !env.getRequiredProperty("banking.password-reset.enabled", Boolean.class)) {
            throw new IllegalStateException("Production requires email verification and password recovery");
        }
        for (String key : new String[]{"spring.mail.username", "spring.mail.password", "banking.email-verification.from"}) {
            if (env.getProperty(key, "").isBlank()) {
                throw new IllegalStateException("Missing production setting: " + key);
            }
        }
    }
}
