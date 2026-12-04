package com.learnspace.backend.dto;

public final class TeacherDtos {

    private TeacherDtos() {
    }

    public record Result<T>(boolean success, T data) {
    }

    public record MutationResponse<T>(boolean success, String message, T data) {
    }
}
