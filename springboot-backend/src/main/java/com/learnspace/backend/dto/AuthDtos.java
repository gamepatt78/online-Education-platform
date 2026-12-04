package com.learnspace.backend.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.JsonNode;

public final class AuthDtos {

    private AuthDtos() {
    }

    public record LoginRequest(String email, String password) {
    }

    public record RegistrationRequest(String name, String email, String phone, String dob,
                                      String designation, String password, JsonNode confirmPassword,
                                      JsonNode degrees) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record UserView(int id, String name, String email, String designation, String role,
                           @JsonProperty("is_active") Boolean active) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record AuthResponse(boolean success, String message, String token, UserView user) {
    }

    public record ErrorResponse(boolean success, String message) {
    }
}
