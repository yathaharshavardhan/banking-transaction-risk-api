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
    void sendsOnlyToTheStoredAddressAndKeepsAccountExistencePrivate() throws Exception {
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

    private String linkToken(String email) throws Exception {
        SimpleMailMessage message = delivered.poll(5, TimeUnit.SECONDS);
        assertThat(message).isNotNull();
        assertThat(message.getTo()).containsExactly(email);
        assertThat(message.getText()).contains(ORIGIN + "/#reset-password?token=");
        String token = message.getText().split("token=", 2)[1].split("\\s", 2)[0];
        assertThat(token).matches("[A-Za-z0-9_-]{43}");
        return token;
    }
}
