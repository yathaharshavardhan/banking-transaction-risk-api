package com.banking;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

@SpringBootTest(properties = {
        "spring.datasource.url=${BANKING_TEST_DB_URL:}",
        "spring.datasource.username=${BANKING_TEST_DB_USERNAME:}",
        "spring.datasource.password=${BANKING_TEST_DB_PASSWORD:}",
        "banking.jwt.secret=Rml4ZWQgdGVzdCBzaWduaW5nIGtleSBmb3IgbG9jYWwgQ0k=",
        "banking.welcome-credit.enabled=true",
        "banking.email-verification.enabled=true",
        "banking.email-verification.capture=true"
})
@ActiveProfiles("staging")
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "BANKING_TEST_DB_URL", matches = ".+")
class EmailVerificationIntegrationTests {
    private static final String PASSWORD = "IntegrationTest123!";
    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper json;
    @Autowired private JdbcTemplate jdbc;

    @Test
    void verifiesNewUserOnceBeforeOpeningTheirFundedAccount() throws Exception {
        String email = register();
        String customer = login(email);
        String adminEmail = register();
        jdbc.update("UPDATE users SET role = 'ADMIN' WHERE email = ?", adminEmail);
        String admin = login(adminEmail);
        String olderEmail = register();
        send(login(olderEmail)).andExpect(status().isOk());
        jdbc.update("""
                UPDATE email_verifications SET requested_at = now() - interval '2 minutes'
                WHERE user_id = (SELECT id FROM users WHERE email = ?)
                """, olderEmail);

        mvc.perform(get("/api/auth/me").header("Authorization", customer))
                .andExpect(status().isOk()).andExpect(jsonPath("$.emailVerificationRequired").value(true))
                .andExpect(jsonPath("$.emailVerified").value(false));
        mvc.perform(post("/api/accounts").header("Authorization", customer)).andExpect(status().isForbidden());
        mvc.perform(post("/api/auth/verification/send")).andExpect(status().isUnauthorized());
        send(customer).andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("Your link is ready in the admin’s staging inbox."));
        send(customer).andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.message")
                        .value("A staging link is already available to an admin. Wait one minute to create another."));
        inbox(customer, email).andExpect(status().isForbidden());
        mvc.perform(get("/api/admin/verification/inbox")).andExpect(status().isUnauthorized());
        pending(customer).andExpect(status().isForbidden());
        pending(admin).andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.content[0].email").value(email))
                .andExpect(jsonPath("$.content[?(@.email == '%s')].requestedAt", email).isNotEmpty())
                .andExpect(jsonPath("$.content[?(@.email == '%s')].expiresAt", email).isNotEmpty())
                .andExpect(jsonPath("$.content[*].path").isEmpty())
                .andExpect(jsonPath("$.content[*].token").isEmpty());
        mvc.perform(get("/api/admin/verification/inbox?page=-1").header("Authorization", admin))
                .andExpect(status().isBadRequest());
        String path = json.readTree(inbox(admin, email).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store")).andReturn()
                .getResponse().getContentAsByteArray()).get("path").asText();
        assertThat(path).startsWith("/#verify-email?token=");
        String token = path.substring("/#verify-email?token=".length());
        String storedHash = jdbc.queryForObject("SELECT token_hash FROM email_verifications WHERE staging_token = ?",
                String.class, token);
        assertThat(storedHash).matches("[a-f0-9]{64}").isNotEqualTo(token);
        confirm(token).andExpect(status().isOk());
        confirm(token).andExpect(status().isBadRequest());
        inbox(admin, email).andExpect(status().isNotFound());
        pending(admin).andExpect(status().isOk())
                .andExpect(jsonPath("$.content[?(@.email == '%s')]", email).isEmpty());
        mvc.perform(get("/api/auth/me").header("Authorization", customer))
                .andExpect(status().isOk()).andExpect(jsonPath("$.emailVerified").value(true));
        mvc.perform(post("/api/accounts").header("Authorization", customer))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.balance").value(10000));
        mvc.perform(post("/api/accounts").header("Authorization", customer))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.balance").value(0));
    }

    @Test
    void replacesAnOldLinkAndRejectsAnExpiredLink() throws Exception {
        String email = register();
        String customer = login(email);
        send(customer).andExpect(status().isOk());
        String previous = stagingToken(email);
        jdbc.update("""
                UPDATE email_verifications SET requested_at = now() - interval '2 minutes'
                WHERE staging_token = ?
                """, previous);
        send(customer).andExpect(status().isOk());
        confirm(previous).andExpect(status().isBadRequest());
        String replacement = stagingToken(email);
        jdbc.update("""
                UPDATE email_verifications
                SET requested_at = now() - interval '31 minutes', expires_at = now() - interval '1 minute'
                WHERE staging_token = ?
                """, replacement);
        confirm(replacement).andExpect(status().isBadRequest());
        mvc.perform(post("/api/accounts").header("Authorization", customer)).andExpect(status().isForbidden());
        String adminEmail = register();
        jdbc.update("UPDATE users SET role = 'ADMIN' WHERE email = ?", adminEmail);
        pending(login(adminEmail)).andExpect(status().isOk())
                .andExpect(jsonPath("$.content[?(@.email == '%s')]", email).isEmpty());
    }

    @Test
    void letsExistingUsersKeepUsingTheirAccountsAndVerifyVoluntarily() throws Exception {
        String email = register();
        jdbc.update("UPDATE users SET email_verification_required = FALSE WHERE email = ?", email);
        String customer = login(email);
        mvc.perform(post("/api/accounts").header("Authorization", customer)).andExpect(status().isCreated());
        send(customer).andExpect(status().isOk());
        confirm(stagingToken(email)).andExpect(status().isOk());
        mvc.perform(get("/api/accounts/me").header("Authorization", customer))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1));
    }

    private String register() throws Exception {
        String email = UUID.randomUUID() + "@example.com";
        mvc.perform(post("/api/auth/register").contentType("application/json").content(json.writeValueAsString(
                Map.of("email", email, "password", PASSWORD, "name", "Verification Tester"))))
                .andExpect(status().isCreated());
        return email;
    }

    private String login(String email) throws Exception {
        byte[] result = mvc.perform(post("/api/auth/login").contentType("application/json")
                        .content(json.writeValueAsString(Map.of("email", email, "password", PASSWORD))))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
        return "Bearer " + json.readTree(result).get("accessToken").asText();
    }

    private ResultActions send(String token) throws Exception {
        return mvc.perform(post("/api/auth/verification/send").header("Authorization", token));
    }

    private ResultActions inbox(String token, String email) throws Exception {
        return mvc.perform(post("/api/admin/verification/inbox").header("Authorization", token)
                .contentType("application/json").content(json.writeValueAsString(Map.of("email", email))));
    }

    private ResultActions pending(String token) throws Exception {
        return mvc.perform(get("/api/admin/verification/inbox").header("Authorization", token));
    }

    private ResultActions confirm(String token) throws Exception {
        return mvc.perform(post("/api/auth/verification/confirm").contentType("application/json")
                .content(json.writeValueAsString(Map.of("token", token))));
    }

    private String stagingToken(String email) {
        return jdbc.queryForObject("""
                SELECT v.staging_token FROM email_verifications v JOIN users u ON u.id = v.user_id
                WHERE u.email = ?
                """, String.class, email);
    }
}
