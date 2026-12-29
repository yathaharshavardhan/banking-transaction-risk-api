package com.banking;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.banking.config.DemoData;
import com.banking.config.ProductionSettings;
import com.banking.controller.TopUpController;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest(properties = {
        "spring.datasource.url=${BANKING_TEST_DB_URL:}",
        "spring.datasource.username=${BANKING_TEST_DB_USERNAME:}",
        "spring.datasource.password=${BANKING_TEST_DB_PASSWORD:}",
        "banking.jwt.secret=Rml4ZWQgdGVzdCBzaWduaW5nIGtleSBmb3IgbG9jYWwgQ0k=",
        "banking.welcome-credit.enabled=true",
        "spring.mail.username=sender@example.invalid",
        "spring.mail.password=integration-test-only",
        "banking.email-verification.from=sender@example.invalid"
})
@AutoConfigureMockMvc
@ActiveProfiles("production")
@EnabledIfEnvironmentVariable(named = "BANKING_TEST_DB_URL", matches = ".+")
class ProductionReleaseIntegrationTests {
    @Autowired private ApplicationContext context;
    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper json;
    @MockitoBean private JavaMailSenderImpl mail;

    @Test
    void verifiesThePublicEmailBeforeCreditingOnlyTheFirstAccount() throws Exception {
        assertThat(context.getBeansOfType(ProductionSettings.class)).hasSize(1);
        assertThat(context.getBeansOfType(DemoData.class)).isEmpty();
        assertThat(context.getBeansOfType(TopUpController.class)).isEmpty();
        mvc.perform(get("/app/config")).andExpect(status().isOk())
                .andExpect(jsonPath("$.demoFunding").value(false))
                .andExpect(jsonPath("$.emailVerification").value(true))
                .andExpect(jsonPath("$.verificationInbox").value(false))
                .andExpect(jsonPath("$.passwordReset").value(true));

        String email = UUID.randomUUID() + "@example.invalid";
        String password = UUID.randomUUID().toString();
        mvc.perform(post("/api/auth/register").contentType("application/json").content(json.writeValueAsString(
                Map.of("name", "Release Test", "email", email, "password", password))))
                .andExpect(status().isCreated());
        String response = mvc.perform(post("/api/auth/login").contentType("application/json")
                .content(json.writeValueAsString(Map.of("email", email, "password", password))))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String auth = "Bearer " + json.readTree(response).get("accessToken").asText();
        mvc.perform(post("/api/accounts").header("Authorization", auth)).andExpect(status().isForbidden());
        mvc.perform(post("/api/auth/verification/send").header("Authorization", auth)).andExpect(status().isOk());
        var sent = ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(mail).send(sent.capture());
        assertThat(sent.getValue().getTo()).containsExactly(email);
        String origin = "https://banking-ledger-six.vercel.app/#verify-email?token=";
        String link = sent.getValue().getText().lines().filter(line -> line.startsWith(origin)).findFirst().orElseThrow();
        String token = link.substring(origin.length());
        mvc.perform(post("/api/auth/verification/confirm").contentType("application/json")
                .content(json.writeValueAsString(Map.of("token", token)))).andExpect(status().isOk());
        mvc.perform(post("/api/accounts").header("Authorization", auth)).andExpect(status().isCreated())
                .andExpect(jsonPath("$.balance").value(10000));
        mvc.perform(post("/api/accounts").header("Authorization", auth)).andExpect(status().isCreated())
                .andExpect(jsonPath("$.balance").value(0));
    }
}
