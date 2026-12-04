package com.learnspace.backend.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.JsonNode;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

public final class StudentDtos {

    private StudentDtos() {
    }

    public record Result<T>(boolean success, T data) {
    }

    public record Catalog(boolean success, List<JsonNode> data, List<JsonNode> enrollments) {
    }

    public record EnrollmentResponse(boolean success, String message, JsonNode data) {
    }

    public record CertificateIssue(boolean created, JsonNode data) {
    }

    public record ExamResultSaveResponse(boolean success, String message, JsonNode data) {
    }

    public record ProgressResponse(boolean success, ProgressData data) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ProgressData(long courseId, JsonNode progress, boolean completed) {
    }

    public record StudentProfile(
            int id, String name, String email, String phone, String dob, String designation) {
    }

    public record ProfileUpdateResponse(boolean success, String message, StudentProfile data) {
    }

    public record BillingResponse(boolean success, BillingData data) {
    }

    public record BillingData(
            BillingProfile billingProfile,
            List<RegisteredCourse> registeredCourses,
            BillingSummary summary,
            List<JsonNode> feeBreakdown,
            List<BillingTransaction> transactions,
            List<JsonNode> invoices,
            List<JsonNode> installments,
            boolean paymentProviderConfigured,
            String paymentUnavailableMessage) {
    }

    public record BillingProfile(int studentId, String name, String email) {
    }

    public record RegisteredCourse(BigDecimal courseId, String title, JsonNode enrolledAt) {
    }

    public record BillingSummary(
            BigDecimal totalFees,
            BigDecimal amountPaid,
            String amountPaidCurrency,
            BigDecimal outstandingBalance,
            JsonNode nextPaymentDue) {
    }

    public record BillingTransaction(
            Integer id,
            String description,
            BigDecimal amount,
            String currency,
            String paymentMethod,
            String transactionId,
            String status,
            Instant createdAt) {
    }

    public record Dashboard(
            @JsonProperty("enrolled_courses_count") long enrolled,
            @JsonProperty("completed_courses_count") long completed,
            @JsonProperty("ongoing_courses_count") long ongoing,
            @JsonProperty("certificates_earned_count") long certificates,
            @JsonProperty("pending_assignments_count") long pendingAssignments,
            @JsonProperty("upcoming_quizzes_count") long upcomingQuizzes,
            @JsonProperty("pending_activities_count") long pendingActivities,
            List<JsonNode> notifications,
            @JsonProperty("recent_courses") List<JsonNode> recentCourses) {
    }
}
