package com.banking.controller;

import com.banking.dto.request.LoginRequest;
import com.banking.dto.request.RegisterRequest;
import com.banking.dto.response.LoginResponse;
import com.banking.dto.response.UserResponse;
import com.banking.service.AuthService;
import com.banking.service.AccountSecurityService;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/auth")
public class AuthController {
    private final AuthService auth;
    private final AccountSecurityService security;

    public AuthController(AuthService auth, AccountSecurityService security) {
        this.auth = auth;
        this.security = security;
    }

    @PostMapping("/sign-out-everywhere")
    @SecurityRequirement(name = "bearerAuth")
    public Result signOutEverywhere(@AuthenticationPrincipal Jwt jwt) {
        security.signOutEverywhere(Long.parseLong(jwt.getSubject()), sessionVersion(jwt));
        return new Result("Signed out on all devices.");
    }

    @PostMapping("/change-password")
    @SecurityRequirement(name = "bearerAuth")
    public Result changePassword(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody ChangePasswordRequest request) {
        security.changePassword(Long.parseLong(jwt.getSubject()), sessionVersion(jwt), jwt.getClaimAsString("email"),
                request.currentPassword(), request.newPassword());
        return new Result("Password updated. Sign in again on each device.");
    }

    private static long sessionVersion(Jwt jwt) {
        return ((Number) jwt.getClaims().getOrDefault("sessionVersion", 0L)).longValue();
    }

    public record ChangePasswordRequest(
            @NotBlank @Size(max = 72) String currentPassword,
            @NotBlank @Size(min = 8, max = 72) String newPassword) {}
    public record Result(String message) {}

    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    public UserResponse register(@Valid @RequestBody RegisterRequest request) {
        return auth.register(request);
    }

    @PostMapping("/login")
    public LoginResponse login(@Valid @RequestBody LoginRequest request) {
        return auth.login(request);
    }

    @GetMapping("/me")
    @SecurityRequirement(name = "bearerAuth")
    public SessionResponse session(@AuthenticationPrincipal Jwt jwt) {
        var user = auth.currentUser(Long.parseLong(jwt.getSubject()));
        return new SessionResponse(user.getEmail(), user.getRole().name(), user.isEmailVerified(),
                user.needsEmailVerification());
    }

    public record SessionResponse(String email, String role, boolean emailVerified, boolean emailVerificationRequired) {}
}
