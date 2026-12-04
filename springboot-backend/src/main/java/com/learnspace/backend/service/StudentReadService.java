package com.learnspace.backend.service;

import static com.learnspace.backend.repository.LegacyReadStore.Dataset.*;
import static com.learnspace.backend.service.LegacyRecords.number;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.learnspace.backend.dto.StudentDtos.Catalog;
import com.learnspace.backend.dto.StudentDtos.Dashboard;
import com.learnspace.backend.dto.StudentDtos.EnrollmentResponse;
import com.learnspace.backend.dto.StudentDtos.ProgressData;
import com.learnspace.backend.dto.StudentDtos.ProgressResponse;
import com.learnspace.backend.exception.ApiException;
import com.learnspace.backend.repository.LegacyReadStore;
import com.learnspace.backend.security.AccountPrincipal;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@ConditionalOnProperty(name = "learnspace.legacy.directory")
public class StudentReadService {

    private final LegacyReadStore store;

    public StudentReadService(LegacyReadStore store) {
        this.store = store;
    }

    public Catalog catalog(AccountPrincipal account) {
        List<JsonNode> courses = store.read(COURSES).stream()
                .filter(course -> !Set.of("pending", "rejected").contains(course.path("status").asText("")))
                .toList();
        return new Catalog(true, courses, own(store.read(ENROLLMENTS), account));
    }

    @Transactional
    public synchronized EnrollmentResponse enroll(AccountPrincipal account, JsonNode requestedCourseId) {
        long courseId = validCourseId(requestedCourseId);
        JsonNode course = store.read(COURSES).stream()
                .filter(item -> {
                    BigDecimal id = number(item.path("id"));
                    return id != null && id.compareTo(BigDecimal.valueOf(courseId)) == 0;
                })
                .filter(item -> !Set.of("pending", "rejected").contains(item.path("status").asText("")))
                .findFirst()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Course not found."));

        List<JsonNode> enrollments = store.readForUpdate(ENROLLMENTS);
        boolean alreadyEnrolled = own(enrollments, account).stream()
                .anyMatch(item -> {
                    BigDecimal id = number(item.path("course_id"));
                    return id != null && id.compareTo(BigDecimal.valueOf(courseId)) == 0;
                });
        if (alreadyEnrolled) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Already enrolled in this course.");
        }

        ObjectNode enrollment = JsonNodeFactory.instance.objectNode();
        enrollment.put("id", nextEnrollmentId(enrollments));
        enrollment.put("user_id", account.id());
        enrollment.put("user_email", account.email().toLowerCase(Locale.ROOT));
        if (course.has("id")) {
            enrollment.set("course_id", course.get("id"));
        }
        if (course.has("title")) {
            enrollment.set("course_title", course.get("title"));
        }
        enrollment.put("enrolled_at", Instant.now().toString());
        enrollment.put("progress", 0);
        enrollment.put("status", "active");

        List<JsonNode> updated = new ArrayList<>(enrollments);
        updated.add(enrollment);
        store.writeEnrollments(updated);
        return new EnrollmentResponse(true,
                "Successfully enrolled in " + course.path("title").asText("undefined") + "!",
                enrollment);
    }

    public ProgressResponse progress(AccountPrincipal account, String requestedCourseId) {
        long courseId = validCourseId(requestedCourseId);
        JsonNode enrollment = own(store.read(ENROLLMENTS), account).stream()
                .filter(item -> {
                    BigDecimal id = number(item.path("course_id"));
                    return id != null && id.compareTo(BigDecimal.valueOf(courseId)) == 0;
                })
                .findFirst()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Enrollment not found."));
        JsonNode progress = enrollment.get("progress");
        BigDecimal value = number(progress);
        if (progress != null && progress.isBoolean()) {
            value = progress.booleanValue() ? BigDecimal.ONE : BigDecimal.ZERO;
        }
        boolean completed = "completed".equals(enrollment.path("status").asText())
                || (value != null && value.compareTo(BigDecimal.valueOf(100)) >= 0);
        return new ProgressResponse(true, new ProgressData(courseId, progress, completed));
    }

    public Dashboard dashboard(AccountPrincipal account) {
        List<JsonNode> enrollments = own(store.read(ENROLLMENTS), account);
        Set<BigDecimal> courseIds = ids(enrollments, "course_id");
        Set<BigDecimal> submitted = ids(own(store.read(SUBMISSIONS), account), "assignment_id");
        long assignments = store.read(ASSIGNMENTS).stream()
                .filter(item -> includes(courseIds, item.path("course_id")))
                .filter(item -> !includes(submitted, item.path("id"))).count();
        Instant now = Instant.now();
        long quizzes = store.read(QUIZZES).stream()
                .filter(item -> includes(courseIds, item.path("course_id")))
                .filter(item -> !quizDeadline(item).isBefore(now)).count();
        long completed = enrollments.stream()
                .filter(item -> "completed".equals(item.path("status").asText()) ||
                        (item.path("progress").isNumber() && progress(item) == 0)).count();
        long ongoing = enrollments.stream().filter(item -> !"completed".equals(item.path("status").asText())
                && !item.path("progress").isMissingNode() && progress(item) < 0).count();
        List<JsonNode> notifications = store.read(NOTIFICATIONS).stream()
                .filter(item -> visibleNotification(item.path("target").asText(""), account)).limit(5).toList();
        List<JsonNode> recent = store.read(COURSES).stream()
                .filter(item -> !"pending".equals(item.path("status").asText())).limit(4).toList();
        return new Dashboard(enrollments.size(), completed, ongoing, own(store.read(CERTIFICATES), account).size(),
                assignments, quizzes, assignments + quizzes, notifications, recent);
    }

    private static List<JsonNode> own(List<JsonNode> records, AccountPrincipal account) {
        return records.stream().filter(item -> LegacyRecords.belongsTo(item, "user_id", "user_email", account)).toList();
    }

    private static Set<BigDecimal> ids(List<JsonNode> records, String field) {
        return records.stream().map(item -> number(item.path(field))).filter(Objects::nonNull).collect(Collectors.toSet());
    }

    private static boolean includes(Set<BigDecimal> ids, JsonNode value) {
        BigDecimal id = number(value);
        return id != null && ids.contains(id);
    }

    private static int progress(JsonNode enrollment) {
        JsonNode value = enrollment.path("progress");
        BigDecimal progress = number(value);
        if (value.isNull() || value.isBoolean() || (value.isTextual() && value.asText().isBlank())) {
            return -1; // Express compares these values numerically to 100.
        }
        return progress == null ? 1 : progress.compareTo(BigDecimal.valueOf(100));
    }

    private static boolean visibleNotification(String target, AccountPrincipal account) {
        return "all".equals(target) || Integer.toString(account.id()).equals(target)
                || target.equalsIgnoreCase(account.email());
    }

    private static Instant quizDeadline(JsonNode quiz) {
        JsonNode deadline = quiz.path("due_at");
        if (deadline.isMissingNode() || deadline.isNull() || deadline.asText().isEmpty()) {
            deadline = quiz.path("deadline");
        }
        if (deadline.isNumber()) {
            return Instant.ofEpochMilli(deadline.asLong());
        }
        String text = deadline.asText();
        try {
            return Instant.parse(text);
        } catch (DateTimeParseException ignored) {
            // Legacy data also contains dates and timestamps without offsets.
        }
        try {
            return LocalDateTime.parse(text).toInstant(ZoneOffset.UTC);
        } catch (DateTimeParseException ignored) {
            // Date-only values are interpreted at UTC midnight.
        }
        try {
            return LocalDate.parse(text).atStartOfDay().toInstant(ZoneOffset.UTC);
        } catch (DateTimeParseException ignored) {
            return Instant.MIN;
        }
    }

    private static long validCourseId(JsonNode value) {
        BigDecimal id = number(value);
        if (value != null && value.isBoolean()) {
            id = value.booleanValue() ? BigDecimal.ONE : BigDecimal.ZERO;
        }
        return validCourseId(id);
    }

    private static long validCourseId(String value) {
        BigDecimal id;
        try {
            id = new BigDecimal(value);
        } catch (NumberFormatException exception) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "A valid courseId is required.");
        }
        return validCourseId(id);
    }

    private static long validCourseId(BigDecimal id) {
        if (id == null || id.stripTrailingZeros().scale() > 0) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "A valid courseId is required.");
        }
        try {
            long courseId = id.longValueExact();
            if (courseId < 1 || courseId > 9_007_199_254_740_991L) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "A valid courseId is required.");
            }
            return courseId;
        } catch (ArithmeticException exception) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "A valid courseId is required.");
        }
    }

    private static long nextEnrollmentId(List<JsonNode> enrollments) {
        long maxId = 0;
        for (JsonNode enrollment : enrollments) {
            BigDecimal id = number(enrollment.path("id"));
            if (id == null || id.stripTrailingZeros().scale() > 0) {
                throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE,
                        "Enrollment data is temporarily unavailable.");
            }
            try {
                maxId = Math.max(maxId, id.longValueExact());
            } catch (ArithmeticException exception) {
                throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE,
                        "Enrollment data is temporarily unavailable.");
            }
        }
        if (maxId >= 9_007_199_254_740_991L) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE,
                    "Enrollment data is temporarily unavailable.");
        }
        return maxId + 1;
    }
}
