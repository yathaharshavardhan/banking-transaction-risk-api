package com.banking;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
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
        "springdoc.api-docs.enabled=true"
})
@AutoConfigureMockMvc
@ActiveProfiles("demo")
@EnabledIfEnvironmentVariable(named = "BANKING_TEST_DB_URL", matches = ".+")
class BankingTransactionRiskApiApplicationTests {
    private static final String PASSWORD = "IntegrationTest123!";
    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper json;
    @Autowired private JdbcTemplate jdbc;

    @Test
    void registrationLoginAccountOwnershipAndPublicEndpoints() throws Exception {
        mvc.perform(get("/actuator/health")).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("UP"));
        mvc.perform(get("/actuator/health/readiness")).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));
        mvc.perform(get("/v3/api-docs")).andExpect(status().isOk())
                .andExpect(jsonPath("$.paths['/api/transactions/transfer']").exists())
                .andExpect(jsonPath("$.paths['/api/accounts/{id}/top-ups'].post").exists());
        mvc.perform(get("/api/accounts/me")).andExpect(status().isUnauthorized()).andExpect(jsonPath("$.path").exists());
        mvc.perform(get("/api/accounts/me").header("Authorization", "Bearer invalid"))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.status").value(401));

        String email = UUID.randomUUID() + "@example.com";
        var registration = Map.of("name", "Banking Tester", "email", email.toUpperCase(), "password", PASSWORD, "role", "ADMIN");
        mvc.perform(post("/api/auth/register").contentType("application/json").content(json.writeValueAsString(registration)))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.role").value("CUSTOMER"))
                .andExpect(jsonPath("$.email").value(email)).andExpect(jsonPath("$.passwordHash").doesNotExist());
        mvc.perform(post("/api/auth/register").contentType("application/json").content(json.writeValueAsString(registration)))
                .andExpect(status().isConflict());
        loginRequest(email, "WrongPassword123!").andExpect(status().isUnauthorized());

        String token = login(email, PASSWORD);
        Wallet first = open(token, "0.00");
        Wallet second = open(token, "0.00");
        assertThat(first.number()).isNotEqualTo(second.number());
        mvc.perform(get("/api/accounts/me").header("Authorization", token))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(2));
        mvc.perform(get("/api/accounts/{id}", first.id()).header("Authorization", customer()))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/admin/risk/alerts").header("Authorization", token))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.status").value(403));
    }

    @Test
    void invalidatesOnlyTheAffectedUsersSessionsWhenTheirVersionChanges() throws Exception {
        String original = customer();
        String email = body(mvc.perform(get("/api/auth/me").header("Authorization", original))
                .andExpect(status().isOk())).path("email").asText();
        String anotherSession = login(email, PASSWORD);
        String otherUser = customer();
        jdbc.update("UPDATE users SET session_version = session_version + 1 WHERE email = ?", email);

        mvc.perform(get("/api/auth/me").header("Authorization", original)).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/accounts/me").header("Authorization", anotherSession)).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/auth/me").header("Authorization", otherUser)).andExpect(status().isOk());
        mvc.perform(get("/api/auth/me").header("Authorization", login(email, PASSWORD))).andExpect(status().isOk());
    }

    @Test
    void servesBrowserAppAndRequiresAuthenticationForSessionDetails() throws Exception {
        mvc.perform(get("/")).andExpect(status().isOk()).andExpect(forwardedUrl("index.html"));
        mvc.perform(get("/index.html")).andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("Banking Ledger")));
        mvc.perform(get("/assets/ledger.js")).andExpect(status().isOk());
        mvc.perform(get("/app/config")).andExpect(status().isOk()).andExpect(jsonPath("$.demoFunding").value(true))
                .andExpect(jsonPath("$.passwordReset").value(false));
        mvc.perform(post("/api/auth/forgot-password").contentType("application/json")
                .content("{\"email\":\"alice@banking.example\"}")).andExpect(status().isNotFound());
        mvc.perform(get("/api/auth/me")).andExpect(status().isUnauthorized());
        String token = login("alice@banking.example", "BankingDemo123!");
        mvc.perform(get("/api/auth/me").header("Authorization", token)).andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value("alice@banking.example"))
                .andExpect(jsonPath("$.role").value("CUSTOMER"));
    }

    @Test
    void servesTheFaviconAndLinkedPoliciesWithoutAuthentication() throws Exception {
        mvc.perform(get("/index.html")).andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("href=\"/privacy.html\"")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("href=\"/terms.html\"")));
        mvc.perform(get("/favicon.svg")).andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith("image/svg+xml"));
        mvc.perform(get("/privacy.html")).andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("<h1>Privacy Policy</h1>")));
        mvc.perform(get("/terms.html")).andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("<h1>Terms and Conditions</h1>")));
    }

    @Test
    void fundsNewAccountAndPreservesOriginalReceiptAfterTransfer() throws Exception {
        String token = customer();
        Wallet source = open(token);
        Wallet receiver = open(customer());
        String key = UUID.randomUUID().toString();
        JsonNode receipt = body(topUp(token, source, "100.50", key).andExpect(status().isOk())
                .andExpect(jsonPath("$.amount").value(100.50)).andExpect(jsonPath("$.currency").value("INR")));
        transfer(token, source, receiver, "20.00", key).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUCCESS"));
        assertThat(body(topUp(token, source, "100.5", key).andExpect(status().isOk()))).isEqualTo(receipt);

        mvc.perform(get("/api/accounts/{id}", source.id()).header("Authorization", token))
                .andExpect(status().isOk()).andExpect(jsonPath("$.balance").value(80.50));
        mvc.perform(get("/api/accounts/{id}/top-ups?size=1", source.id()).header("Authorization", token))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].referenceId").value(key))
                .andExpect(jsonPath("$.content[0].balanceAfter").value(100.50));
        mvc.perform(get("/api/transactions/history").header("Authorization", token))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].referenceId").value(key));
        assertBalance(receiver, "20.00");
    }

    @Test
    void grantsWelcomeCreditOnceAcrossConcurrentOpensAndKeepsItsReceipt() throws Exception {
        String owner = welcomeCreditCustomer();
        Callable<Integer> openAccount = () -> responseStatus(mvc.perform(post("/api/accounts")
                .header("Authorization", owner)));
        assertThat(race(openAccount, openAccount)).containsExactly(201, 201);
        JsonNode accounts = body(mvc.perform(get("/api/accounts/me").header("Authorization", owner))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].balance").value(10000))
                .andExpect(jsonPath("$[1].balance").value(0)));
        Wallet source = new Wallet(accounts.get(0).path("id").asLong(), accounts.get(0).path("accountNumber").asText());
        Wallet target = new Wallet(accounts.get(1).path("id").asLong(), accounts.get(1).path("accountNumber").asText());
        open(owner);
        transfer(owner, source, target, "500", null).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUCCESS"));
        assertBalance(source, "9500.00");
        assertBalance(target, "500.00");
        mvc.perform(get("/api/accounts/{id}/funding", source.id()).header("Authorization", owner))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].kind").value("WELCOME_CREDIT"))
                .andExpect(jsonPath("$.content[0].amount").value(10000))
                .andExpect(jsonPath("$.content[0].balanceAfter").value(10000));
        mvc.perform(get("/api/accounts/{id}/funding", source.id()).header("Authorization", customer()))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/accounts/{id}/top-ups", source.id()).header("Authorization", owner))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(0));
    }

    @Test
    void rollsBackTheAccountAndEligibilityWhenTheWelcomeReceiptCannotBeWritten() throws Exception {
        String owner = welcomeCreditCustomer();
        jdbc.execute("""
                ALTER TABLE account_top_ups ADD CONSTRAINT test_welcome_receipt_failure
                CHECK (kind <> 'WELCOME_CREDIT') NOT VALID
                """);
        try {
            mvc.perform(post("/api/accounts").header("Authorization", owner))
                    .andExpect(status().isInternalServerError());
        } finally {
            jdbc.execute("ALTER TABLE account_top_ups DROP CONSTRAINT test_welcome_receipt_failure");
        }
        mvc.perform(get("/api/accounts/me").header("Authorization", owner))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        mvc.perform(post("/api/accounts").header("Authorization", owner))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.balance").value(10000));
    }

    @Test
    void authorizesFundingAndSerializesRetries() throws Exception {
        String owner = customer();
        String other = customer();
        Wallet account = open(owner);
        Wallet second = open(owner);
        String key = UUID.randomUUID().toString();
        mvc.perform(post("/api/accounts/{id}/top-ups", account.id())).andExpect(status().isUnauthorized());
        topUp(other, account, "25.00", key).andExpect(status().isNotFound());
        mvc.perform(get("/api/accounts/{id}/top-ups", account.id()).header("Authorization", other))
                .andExpect(status().isNotFound());
        topUp(owner, account, "25.001", key).andExpect(status().isBadRequest());
        mvc.perform(post("/api/accounts/{id}/top-ups", account.id()).header("Authorization", owner)
                        .contentType("application/json").content("{\"amount\":25}"))
                .andExpect(status().isBadRequest());

        Callable<Integer> retry = () -> responseStatus(topUp(owner, account, "25.00", key));
        assertThat(race(retry, retry)).containsExactly(200, 200);
        topUp(owner, account, "26.00", key).andExpect(status().isConflict());
        topUp(owner, second, "25.00", key).andExpect(status().isConflict());
        assertBalance(account, "25.00");
        assertBalance(second, "0.00");
        assertThat(jdbc.queryForObject("select count(*) from account_top_ups where account_id = ?",
                Long.class, account.id())).isEqualTo(1L);

        String nextKey = UUID.randomUUID().toString();
        assertThat(race(() -> responseStatus(topUp(owner, account, "10.00", nextKey)),
                () -> responseStatus(transfer(owner, account, second, "5.00", null))))
                .containsExactly(200, 200);
        assertBalance(account, "30.00");
        assertBalance(second, "5.00");
    }

    @Test
    void doesNotCreditIfFundingLedgerInsertFails() throws Exception {
        String token = customer();
        Wallet account = open(token);
        String key = UUID.randomUUID().toString();
        jdbc.execute("alter table account_top_ups add constraint test_top_up_write_failure check (amount < 0) not valid");
        try {
            topUp(token, account, "50.00", key).andExpect(status().isInternalServerError());
        } finally {
            jdbc.execute("alter table account_top_ups drop constraint test_top_up_write_failure");
        }
        assertBalance(account, "0.00");
        topUp(token, account, "50.00", key).andExpect(status().isOk());
        assertBalance(account, "50.00");
    }

    @Test
    void settlesOwnAccountTransfersAndRejectsInvalidRequests() throws Exception {
        String customer = customer();
        Wallet source = open(customer, "100.00");
        Wallet target = open(customer, "0.00");
        String key = UUID.randomUUID().toString();
        transfer(customer, source, source, "1.00", UUID.randomUUID().toString()).andExpect(status().isBadRequest());
        transfer(customer, source, target, "1.001", key).andExpect(status().isBadRequest());
        transfer(customer, source, target, "101.00", key).andExpect(status().isUnprocessableEntity());
        mvc.perform(post("/api/transactions/transfer").header("Authorization", customer)
                        .contentType("application/json").content("{"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.message").value("Invalid request body"));
        long id = body(transfer(customer, source, target, "32.50", key).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUCCESS"))
                .andExpect(jsonPath("$.currency").value("INR"))).path("id").asLong();
        transfer(customer, source, target, "32.5", key).andExpect(status().isOk()).andExpect(jsonPath("$.id").value(id));
        transfer(customer, source, target, "33.00", key).andExpect(status().isConflict());
        transfer(customer(), source, target, "32.50", key).andExpect(status().isConflict())
                .andExpect(jsonPath("$.referenceId").doesNotExist());
        mvc.perform(get("/api/transactions/{id}", id).header("Authorization", customer()))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/transactions/history?size=1").header("Authorization", customer))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].id").value(id));
        mvc.perform(get("/api/transactions/history?size=101").header("Authorization", customer))
                .andExpect(status().isBadRequest());
        assertBalance(source, "67.50");
        assertBalance(target, "32.50");
    }

    @Test
    void flagsTransfersPersistsBlocksAndOnlyUpdatesReviewStatus() throws Exception {
        String from = customer();
        String to = customer();
        String admin = login("admin@banking.example", "BankingDemo123!");
        Wallet source = open(from, "250000.00");
        Wallet beneficiary = open(to, "0.00");
        Wallet newBeneficiary = open(to, "0.00");
        long flaggedId = body(transfer(from, source, beneficiary, "50000.01", null).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("FLAGGED"))).path("id").asLong();
        transfer(from, source, beneficiary, "1.00", null).andExpect(status().isOk());
        transfer(from, source, beneficiary, "1.00", null).andExpect(status().isOk());

        String key = UUID.randomUUID().toString();
        for (int attempt = 0; attempt < 2; attempt++) {
            transfer(from, source, newBeneficiary, "60000.00", key).andExpect(status().isUnprocessableEntity())
                    .andExpect(jsonPath("$.referenceId").value(key));
        }
        long blockedId = jdbc.queryForObject("select id from transactions where reference_id = ?", Long.class, key);
        long riskId = jdbc.queryForObject("select id from risk_alerts where transaction_id = ?", Long.class, blockedId);
        assertThat(jdbc.queryForObject("select risk_score from risk_alerts where id = ?", Integer.class, riskId)).isEqualTo(70);
        mvc.perform(get("/api/transactions/{id}", blockedId).header("Authorization", from))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("BLOCKED"));
        mvc.perform(get("/api/transactions/{id}", blockedId).header("Authorization", to))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/transactions/{id}", flaggedId).header("Authorization", to))
                .andExpect(status().isOk());
        mvc.perform(get("/api/admin/risk/alerts").header("Authorization", admin))
                .andExpect(status().isOk()).andExpect(jsonPath("$.content[0].transactionId").value(blockedId));
        review(admin, riskId, "APPROVED").andExpect(status().isOk()).andExpect(jsonPath("$.reviewStatus").value("APPROVED"));
        review(admin, riskId, "APPROVED").andExpect(status().isOk());
        review(admin, riskId, "REJECTED").andExpect(status().isConflict());
        assertBalance(source, "199997.99");
        assertBalance(beneficiary, "50002.01");
        assertBalance(newBeneficiary, "0.00");
    }

    @Test
    void serializesConcurrentRetriesAndPreventsOverdraft() throws Exception {
        String token = customer();
        Wallet source = open(token, "100.00");
        Wallet first = open(token, "0.00");
        Wallet second = open(token, "0.00");
        String replayKey = UUID.randomUUID().toString();
        Callable<Integer> sameRequest = () -> responseStatus(transfer(token, source, first, "30.00", replayKey));
        assertThat(race(sameRequest, sameRequest)).containsExactly(200, 200);
        assertBalance(source, "70.00");
        assertBalance(first, "30.00");

        assertThat(race(() -> responseStatus(transfer(token, source, first, "60.00", null)),
                        () -> responseStatus(transfer(token, source, second, "60.00", null))))
                .containsExactlyInAnyOrder(200, 422);
        assertBalance(source, "10.00");
        assertThat(balance(first).add(balance(second))).isEqualByComparingTo("90.00");

        var opposing = race(() -> responseStatus(transfer(token, first, second, "1.00", null)),
                () -> responseStatus(transfer(token, second, first, "1.00", null)));
        assertThat(opposing).contains(200).allMatch(status -> status == 200 || status == 422);
        assertThat(balance(first).add(balance(second))).isEqualByComparingTo("90.00");
    }

    @Test
    void rollsBackBalancesAndLedgerWhenRiskAlertCannotBeWritten() throws Exception {
        String token = customer();
        Wallet source = open(token, "100000.00");
        Wallet target = open(token, "0.00");
        String key = UUID.randomUUID().toString();
        // An alert insert must fail after the ledger insert has already taken place.
        jdbc.execute("alter table risk_alerts add constraint test_alert_write_failure check (risk_score < 0) not valid");
        try {
            transfer(token, source, target, "50000.01", key).andExpect(status().isInternalServerError());
        } finally {
            jdbc.execute("alter table risk_alerts drop constraint test_alert_write_failure");
        }
        assertBalance(source, "100000.00");
        assertBalance(target, "0.00");
        assertThat(jdbc.queryForObject("select count(*) from transactions where reference_id = ?", Long.class, key)).isZero();
        transfer(token, source, target, "50000.01", key).andExpect(status().isOk());
    }

    private String customer() throws Exception {
        String email = UUID.randomUUID() + "@example.com";
        mvc.perform(post("/api/auth/register").contentType("application/json")
                        .content(json.writeValueAsString(Map.of("name", "Customer", "email", email, "password", PASSWORD))))
                .andExpect(status().isCreated());
        return login(email, PASSWORD);
    }

    private String welcomeCreditCustomer() throws Exception {
        String token = customer();
        String email = body(mvc.perform(get("/api/auth/me").header("Authorization", token))
                .andExpect(status().isOk())).path("email").asText();
        jdbc.update("UPDATE users SET welcome_credit_pending = TRUE WHERE email = ?", email);
        return token;
    }

    private ResultActions loginRequest(String email, String password) throws Exception {
        return mvc.perform(post("/api/auth/login").contentType("application/json")
                .content(json.writeValueAsString(Map.of("email", email, "password", password))));
    }

    private String login(String email, String password) throws Exception {
        return "Bearer " + body(loginRequest(email, password).andExpect(status().isOk())).path("accessToken").asText();
    }

    private Wallet open(String token, String balance) throws Exception {
        Wallet wallet = open(token);
        jdbc.update("update accounts set balance = ? where id = ?", new BigDecimal(balance), wallet.id());
        return wallet;
    }

    private Wallet open(String token) throws Exception {
        JsonNode result = body(mvc.perform(post("/api/accounts").header("Authorization", token))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.balance").value(0))
                .andExpect(jsonPath("$.currency").value("INR")));
        return new Wallet(result.path("id").asLong(), result.path("accountNumber").asText());
    }

    private ResultActions topUp(String token, Wallet account, String amount, String key) throws Exception {
        return mvc.perform(post("/api/accounts/{id}/top-ups", account.id()).header("Authorization", token)
                .contentType("application/json").content(json.writeValueAsString(Map.of("amount", new BigDecimal(amount),
                        "idempotencyKey", key))));
    }

    private ResultActions transfer(String token, Wallet from, Wallet to, String amount, String key) throws Exception {
        Map<String, Object> request = new HashMap<>(Map.of(
                "sourceAccountId", from.id(), "receiverAccountNumber", to.number(), "amount", new BigDecimal(amount)));
        if (key != null) {
            request.put("idempotencyKey", key);
        }
        return mvc.perform(post("/api/transactions/transfer").header("Authorization", token)
                .contentType("application/json").content(json.writeValueAsString(request)));
    }

    private ResultActions review(String token, long id, String status) throws Exception {
        return mvc.perform(patch("/api/admin/risk/alerts/{id}", id).header("Authorization", token)
                .contentType("application/json").content(json.writeValueAsString(Map.of("reviewStatus", status))));
    }

    private JsonNode body(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsByteArray());
    }

    private static int responseStatus(ResultActions result) {
        return result.andReturn().getResponse().getStatus();
    }

    private static List<Integer> race(Callable<Integer> first, Callable<Integer> second) throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var firstResult = executor.submit(() -> { start.await(); return first.call(); });
            var secondResult = executor.submit(() -> { start.await(); return second.call(); });
            start.countDown();
            return List.of(firstResult.get(10, TimeUnit.SECONDS), secondResult.get(10, TimeUnit.SECONDS));
        }
    }

    private BigDecimal balance(Wallet wallet) {
        return jdbc.queryForObject("select balance from accounts where id = ?", BigDecimal.class, wallet.id());
    }

    private void assertBalance(Wallet wallet, String expected) {
        assertThat(balance(wallet)).isEqualByComparingTo(expected);
    }

    private record Wallet(long id, String number) {}
}
