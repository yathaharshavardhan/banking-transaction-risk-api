package com.banking.service;

import com.banking.exception.BankingException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.mail.MailException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Service;

@Service
public class AccountEmail {
    private static final SecureRandom RANDOM = new SecureRandom();
    private final JavaMailSender mail;
    private final String from;
    private final String origin;

    public AccountEmail(ObjectProvider<JavaMailSender> sender,
            @Value("${banking.email-verification.from}") String from,
            @Value("${banking.email-verification.base-url}") String origin) {
        this.mail = sender.getIfAvailable();
        this.from = from;
        this.origin = origin.replaceFirst("/$", "");
    }

    void requireSender() {
        if (mail == null || from.isBlank() || !validOrigin(origin)) {
            throw new IllegalArgumentException("Account email requires an SMTP sender and an HTTPS app origin");
        }
    }

    void send(String recipient, String subject, String instructions, String path, String footer) {
        var message = new SimpleMailMessage();
        message.setFrom(from);
        message.setTo(recipient);
        message.setSubject(subject);
        message.setText(instructions + "\n\n" + origin + path + "\n\n" + footer);
        try {
            mail.send(message);
        } catch (MailException failure) {
            throw new BankingException(HttpStatus.SERVICE_UNAVAILABLE, "Email could not be sent. Try again shortly");
        }
    }

    static String newToken() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    static String hash(String token) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(token.getBytes(StandardCharsets.US_ASCII)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is unavailable", impossible);
        }
    }

    private static boolean validOrigin(String value) {
        try {
            URI uri = URI.create(value);
            return "https".equalsIgnoreCase(uri.getScheme()) && uri.getHost() != null
                    && uri.getRawUserInfo() == null && uri.getRawQuery() == null && uri.getRawFragment() == null
                    && (uri.getPath().isEmpty() || "/".equals(uri.getPath()));
        } catch (IllegalArgumentException failure) {
            return false;
        }
    }
}
