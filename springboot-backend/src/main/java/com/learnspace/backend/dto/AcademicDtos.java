package com.learnspace.backend.dto;

public final class AcademicDtos {

    private AcademicDtos() {
    }

    public record MessageResponse(boolean success, String message) {
    }

    public record MonitorResult(String status, String message, String saved_image) {
    }
}
