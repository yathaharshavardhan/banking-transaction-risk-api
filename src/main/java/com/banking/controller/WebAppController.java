package com.banking.controller;

import io.swagger.v3.oas.annotations.Hidden;
import org.springframework.core.env.Environment;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@Hidden
@RestController
public class WebAppController {
    private final Environment environment;

    public WebAppController(Environment environment) {
        this.environment = environment;
    }

    @GetMapping("/app/config")
    public WebAppConfig config() {
        return new WebAppConfig(environment.matchesProfiles("demo"));
    }

    public record WebAppConfig(boolean demoFunding) {}
}
