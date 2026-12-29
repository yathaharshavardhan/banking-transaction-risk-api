package com.banking;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.banking.service.PasswordResetService;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

@SpringBootTest(properties = {
        "spring.datasource.url=${BANKING_TEST_DB_URL:}",
        "spring.datasource.username=${BANKING_TEST_DB_USERNAME:}",
        "spring.datasource.password=${BANKING_TEST_DB_PASSWORD:}",
        "banking.jwt.secret=Rml4ZWQgdGVzdCBzaWduaW5nIGtleSBmb3IgbG9jYWwgQ0k=",
        "banking.password-reset.enabled=true",
        "banking.email-verification.enabled=true",
        "banking.email-verification.capture=false",
        "banking.email-verification.base-url=https://staging.example.com",
        "banking.email-verification.from=sender@example.com"
})
@ActiveProfiles("staging")
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "BANKING_TEST_DB_URL", matches = ".+")
class PasswordResetIntegrationTests {
    private static final String PASSWORD = "IntegrationTest123!";
    private static final String ORIGIN = "https://staging.example.com";
    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper json;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private PasswordResetService resets;
    @MockitoBean private JavaMailSender mail;
    private final BlockingQueue<SimpleMailMessage> delivered = new LinkedBlockingQueue<>();

    @BeforeEach
    void captureTestMail() {
        doAnswer(invocation -> {
            delivered.add(invocation.getArgument(0, SimpleMailMessage.class));
            return null;
        }).when(mail).send(any(SimpleMailMessage.class));
    }

    @Test
    void signOutEverywhereRevokesOnlyTheCallersSessionsAndAllowsANewLogin() throws Exception {
        String email = register();
        String first = login(email, PASSWORD);
        String second = login(email, PASSWORD);
        String other = login(register(), PASSWORD);
        mvc.perform(post("/api/auth/sign-out-everywhere")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/auth/sign-out-everywhere").header("Authorization", first))
                .andExpect(status().isOk());
        session(first, 401);
        session(second, 401);
        session(other, 200);
        String fresh = login(email, PASSWORD);
        mvc.perform(post("/api/auth/sign-out-everywhere").header("Authorization", second))
                .andExpect(status().isUnauthorized());
        session(fresh, 200);
    }

    @Test
    void passwordChangeRevokesSessionsAndOutstandingResetLinkAtomically() throws Exception {
        String email = register();
        String first = login(email, PASSWORD);
        String second = login(email, PASSWORD);
        String other = login(register(), PASSWORD);
        resets.request(email);
        String link = linkToken(email);
        change(first, "WrongPassword", "NewCredential321!").andExpect(status().isBadRequest());
        change(first, PASSWORD, PASSWORD).andExpect(status().isBadRequest());
        change(first, PASSWORD, "short").andExpect(status().isBadRequest());
        change(first, PASSWORD, "é".repeat(37)).andExpect(status().isBadRequest());
        session(first, 200);
        session(second, 200);
        change(first, PASSWORD, "NewCredential321!").andExpect(status().isOk());
        session(first, 401);
        session(second, 401);
        session(other, 200);
        reset(link, "ExpiredCredential123!").andExpect(status().isBadRequest());
        loginRequest(email, PASSWORD).andExpect(status().isUnauthorized());
        session(login(email, "NewCredential321!"), 200);
    }

    @Test
    void currentPasswordChecksShareTheLoginLimitAndAllowSignOutDuringCooldown() throws Exception {
        String email = register();
        String token = login(email, PASSWORD);
        mvc.perform(post("/api/auth/change-password").contentType("application/json").content("{}"))
                .andExpect(status().isUnauthorized());
        for (int i = 0; i < 4; i++) {
            change(token, "WrongPassword", "NewCredential321!").andExpect(status().isBadRequest());
        }
        loginRequest(email, "WrongPassword").andExpect(status().isTooManyRequests());
        change(token, PASSWORD, "NewCredential321!").andExpect(status().isTooManyRequests())
                .andExpect(header().exists("Retry-After"));
        mvc.perform(post("/api/auth/sign-out-everywhere").header("Authorization", token)).andExpect(status().isOk());
        session(token, 401);
    }

    private ResultActions change(String bearer, String current, String replacement) throws Exception {
        return mvc.perform(post("/api/auth/change-password").header("Authorization", bearer)
                .contentType("application/json").content(json.writeValueAsString(
                        Map.of("currentPassword", current, "newPassword", replacement))));
    }

    @Test
    void sendsOnlyToTheStoredAddressAndKeepsAccountExistencePrivate() throws Exception {
        mvc.perform(get("/app/config")).andExpect(status().isOk()).andExpect(jsonPath("$.passwordReset").value(true));
        String email = register();
        String unknown = UUID.randomUUID() + "@example.com";
        String generic = forgot(unknown).andExpect(status().isAccepted()).andReturn().getResponse().getContentAsString();
        forgot(email.toUpperCase(java.util.Locale.ROOT)).andExpect(status().isAccepted())
                .andExpect(content().string(generic));
        String token = linkToken(email);
        assertThat(jdbc.queryForObject("SELECT token_hash FROM password_resets WHERE user_id = (SELECT id FROM users WHERE email=?)",
                String.class, email)).matches("[0-9a-f]{64}").isNotEqualTo(token);
        resets.request(email);
        assertThat(delivered).isEmpty();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM password_resets r JOIN users u ON u.id = r.user_id WHERE u.email=?",
                Long.class, unknown)).isZero();
    }

    @Test
    void changesPasswordOnceAndRevokesAllSessionsForOnlyTheResetUser() throws Exception {
        String email = register();
        String first = login(email, PASSWORD);
        String second = login(email, PASSWORD);
        String unrelated = login(register(), PASSWORD);
        resets.request(email);
        String link = linkToken(email);
        session(first, 200);
        reset(link, "short").andExpect(status().isBadRequest());
        reset(link, "é".repeat(37)).andExpect(status().isBadRequest());
        String newPassword = "UpdatedPassword123!";
        reset(link, newPassword).andExpect(status().isOk());
        reset(link, "OtherPassword456!").andExpect(status().isBadRequest());
        session(first, 401);
        mvc.perform(get("/api/accounts/me").header("Authorization", second)).andExpect(status().isUnauthorized());
        session(unrelated, 200);
        loginRequest(email, PASSWORD).andExpect(status().isUnauthorized());
        String renewed = login(email, newPassword);
        session(renewed, 200);
        mvc.perform(post("/api/accounts").header("Authorization", renewed)).andExpect(status().isForbidden());
        assertThat(jdbc.queryForObject("SELECT session_version FROM users WHERE email=?", Long.class, email)).isOne();
    }

    @Test
    void rejectsReplacedExpiredAndWrongPurposeLinks() throws Exception {
        String email = register();
        String originalSession = login(email, PASSWORD);
        resets.request(email);
        String first = linkToken(email);
        advanceCooldown(email);
        resets.request(email);
        String replacement = linkToken(email);
        reset(first, "AnotherTest123!").andExpect(status().isBadRequest());
        mvc.perform(post("/api/auth/verification/confirm").contentType("application/json")
                .content(json.writeValueAsString(Map.of("token", replacement)))).andExpect(status().isBadRequest());
        jdbc.update("""
                UPDATE password_resets SET requested_at = now() - interval '16 minutes',
                    expires_at = now() - interval '1 minute' WHERE user_id = (SELECT id FROM users WHERE email = ?)
                """, email);
        reset(replacement, "AnotherTest123!").andExpect(status().isBadRequest());
        session(originalSession, 200);
        login(email, PASSWORD);
    }

    @Test
    void permitsOnlyOneConcurrentRedemption() throws Exception {
        String email = register();
        resets.request(email);
        String token = linkToken(email);
        var start = new CountDownLatch(1);
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var a = executor.submit(() -> {
                start.await();
                return reset(token, "ConcurrentTest123!").andReturn().getResponse().getStatus();
            });
            var b = executor.submit(() -> {
                start.await();
                return reset(token, "ConcurrentTest456!").andReturn().getResponse().getStatus();
            });
            start.countDown();
            assertThat(java.util.List.of(a.get(10, TimeUnit.SECONDS), b.get(10, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder(200, 400);
        }
        assertThat(jdbc.queryForObject("SELECT session_version FROM users WHERE email=?", Long.class, email)).isOne();
    }

    @Test
    void limitsRequestsAcrossResendsAndReopensTheWindowAfterAnHour() throws Exception {
        String email = register();
        for (int i = 0; i < 5; i++) {
            resets.request(email);
            linkToken(email);
            advanceCooldown(email);
        }
        resets.request(email);
        assertThat(delivered).isEmpty();
        jdbc.update("UPDATE password_resets SET window_start=now()-interval '61 minutes' WHERE user_id = (SELECT id FROM users WHERE email=?)", email);
        resets.request(email);
        linkToken(email);
    }

    private void advanceCooldown(String email) {
        jdbc.update("""
                UPDATE password_resets SET requested_at=now()-interval '2 minutes'
                WHERE user_id = (SELECT id FROM users WHERE email=?)
                """, email);
    }

    @Test
    void cooldownAppliesAcrossEmailCaseWithoutExtendingAndResetRestoresAccess() throws Exception {
        String email = register();
        String session = login(email, PASSWORD);
        for (int i = 0; i < 4; i++) {
            loginRequest(email, "WrongPassword").andExpect(status().isUnauthorized())
                    .andExpect(header().doesNotExist("Retry-After"));
        }
        loginRequest(email.toUpperCase(java.util.Locale.ROOT), "WrongPassword")
                .andExpect(status().isTooManyRequests()).andExpect(header().string("Retry-After", "60"));
        jdbc.update("UPDATE sign_in_failures SET blocked_until = now() + interval '25 seconds' WHERE email_hash = ?",
                emailHash(email));
        var response = loginRequest(email, PASSWORD).andExpect(status().isTooManyRequests())
                .andReturn().getResponse();
        assertThat(Integer.parseInt(response.getHeader("Retry-After"))).isBetween(1, 25);
        session(session, 200);
        login(register(), PASSWORD);
        resets.request(email);
        reset(linkToken(email), "Recovered123!").andExpect(status().isOk());
        login(email, "Recovered123!");
        session(session, 401);
    }

    @Test
    void successfulSignInAndExpiredWindowsStartFreshCounts() throws Exception {
        String email = register();
        for (int i = 0; i < 4; i++) loginRequest(email, "WrongPassword").andExpect(status().isUnauthorized());
        login(email, PASSWORD);
        for (int i = 0; i < 4; i++) loginRequest(email, "WrongPassword").andExpect(status().isUnauthorized());
        jdbc.update("UPDATE sign_in_failures SET window_start = now() - interval '11 minutes' WHERE email_hash = ?",
                emailHash(email));
        loginRequest(email, "WrongPassword").andExpect(status().isUnauthorized());
        assertThat(jdbc.queryForObject("SELECT failure_count FROM sign_in_failures WHERE email_hash = ?",
                Integer.class, emailHash(email))).isOne();
        for (int i = 0; i < 3; i++) loginRequest(email, "WrongPassword").andExpect(status().isUnauthorized());
        loginRequest(email, "WrongPassword").andExpect(status().isTooManyRequests());
        jdbc.update("UPDATE sign_in_failures SET blocked_until = now() WHERE email_hash = ?", emailHash(email));
        login(email, PASSWORD);
    }

    @Test
    void concurrentFailuresForAnUnknownEmailUseTheSameLimit() throws Exception {
        String email = UUID.randomUUID() + "@example.com";
        var start = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(6)) {
            var results = new java.util.ArrayList<java.util.concurrent.Future<Integer>>();
            for (int i = 0; i < 6; i++) {
                results.add(pool.submit(() -> {
                    start.await();
                    return loginRequest(email, "WrongPassword").andReturn().getResponse().getStatus();
                }));
            }
            start.countDown();
            var statuses = new java.util.ArrayList<Integer>();
            for (var result : results) statuses.add(result.get(15, TimeUnit.SECONDS));
            assertThat(statuses).containsExactlyInAnyOrder(401, 401, 401, 401, 429, 429);
        }
        loginRequest(email, PASSWORD).andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.startsWith("Too many failed")));
    }

    private String emailHash(String email) {
        return jdbc.queryForObject("SELECT encode(sha256(convert_to(?, 'UTF8')), 'hex')", String.class, email);
    }

    private String register() throws Exception {
        String email = UUID.randomUUID() + "@example.com";
        mvc.perform(post("/api/auth/register").contentType("application/json").content(json.writeValueAsString(
                Map.of("name", "Reset Tester", "email", email, "password", PASSWORD))))
                .andExpect(status().isCreated());
        return email;
    }

    private ResultActions forgot(String email) throws Exception {
        return mvc.perform(post("/api/auth/forgot-password").contentType("application/json")
                .content(json.writeValueAsString(Map.of("email", email))));
    }

    private ResultActions loginRequest(String email, String password) throws Exception {
        return mvc.perform(post("/api/auth/login").contentType("application/json")
                .content(json.writeValueAsString(Map.of("email", email, "password", password))));
    }

    private String login(String email, String password) throws Exception {
        byte[] body = loginRequest(email, password).andExpect(status().isOk()).andReturn()
                .getResponse().getContentAsByteArray();
        return "Bearer " + json.readTree(body).get("accessToken").asText();
    }

    private void session(String bearer, int expected) throws Exception {
        mvc.perform(get("/api/auth/me").header("Authorization", bearer)).andExpect(status().is(expected));
    }

    private ResultActions reset(String token, String password) throws Exception {
        return mvc.perform(post("/api/auth/reset-password").contentType("application/json")
                .content(json.writeValueAsString(Map.of("token", token, "password", password))));
    }

    private String linkToken(String email) throws Exception {
        SimpleMailMessage message = delivered.poll(5, TimeUnit.SECONDS);
        assertThat(message).isNotNull();
        // The mail mock captures the message inside request(). Wait for that transaction
        // to release its user lock before checking the saved digest or consuming the link.
        jdbc.queryForObject("SELECT id FROM users WHERE email = ? FOR UPDATE", Long.class, email);
        assertThat(message.getTo()).containsExactly(email);
        assertThat(message.getText()).contains(ORIGIN + "/#reset-password?token=");
        String token = message.getText().split("token=", 2)[1].split("\\s", 2)[0];
        assertThat(token).matches("[A-Za-z0-9_-]{43}");
        return token;
    }
}
