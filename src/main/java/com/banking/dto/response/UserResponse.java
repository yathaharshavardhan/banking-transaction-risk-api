package com.banking.dto.response;

import com.banking.entity.enums.Role;

public record UserResponse(long id, String name, String email, Role role) {}
