package com.banking.controller;

import com.banking.service.EmailVerificationService;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class EmailVerificationController {
    private final EmailVerificationService verification;

    public EmailVerificationController(EmailVerificationService verification) {
        this.verification = verification;
    }

    @PostMapping("/api/auth/verification/send")
    @SecurityRequirement(name = "bearerAuth")
    public Result send(@AuthenticationPrincipal Jwt jwt) {
        return new Result(verification.send(Long.parseLong(jwt.getSubject())));
    }

    @PostMapping("/api/auth/verification/confirm")
    public Result confirm(@Valid @RequestBody ConfirmRequest request) {
        verification.verify(request.token());
        return new Result("Email verified.");
    }

    @PostMapping("/api/admin/verification/inbox")
    @SecurityRequirement(name = "bearerAuth")
    public ResponseEntity<InboxResponse> inbox(@Valid @RequestBody InboxRequest request) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(new InboxResponse(verification.capturedLink(request.email())));
    }

    @GetMapping("/api/admin/verification/inbox")
    @SecurityRequirement(name = "bearerAuth")
    public ResponseEntity<EmailVerificationService.PendingPage> pending(
            @RequestParam(defaultValue = "0") @PositiveOrZero int page) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(verification.pending(page));
    }

    public record ConfirmRequest(@NotBlank @Pattern(regexp = "[A-Za-z0-9_-]{43}",
            message = "must be a valid verification token") String token) {}
    public record InboxRequest(@NotBlank @Email @Size(max = 150) String email) {}
    public record Result(String message) {}
    public record InboxResponse(String path) {}
}
