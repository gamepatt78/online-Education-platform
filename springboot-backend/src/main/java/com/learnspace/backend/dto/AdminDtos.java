package com.learnspace.backend.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

public final class AdminDtos {

    private AdminDtos() {
    }

    public record Result<T>(boolean success, T data) {
    }

    public record MutationResponse<T>(boolean success, String message, T data) {
    }

    public record StatusResponse(
            boolean success,
            String message,
            @JsonProperty("is_active") boolean active) {
    }

    public record MessageResponse(boolean success, String message) {
    }
}
