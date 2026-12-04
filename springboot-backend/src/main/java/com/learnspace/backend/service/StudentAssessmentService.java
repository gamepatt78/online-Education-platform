package com.learnspace.backend.service;

import static com.learnspace.backend.repository.LegacyReadStore.Dataset.CERTIFICATES;
import static com.learnspace.backend.repository.LegacyReadStore.Dataset.COURSES;
import static com.learnspace.backend.repository.LegacyReadStore.Dataset.ENROLLMENTS;
import static com.learnspace.backend.repository.LegacyReadStore.Dataset.EXAM_RESULTS;
import static com.learnspace.backend.service.LegacyRecords.number;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.learnspace.backend.dto.StudentDtos.CertificateIssue;
import com.learnspace.backend.dto.StudentDtos.ExamResultSaveResponse;
import com.learnspace.backend.dto.StudentDtos.Result;
import com.learnspace.backend.exception.ApiException;
import com.learnspace.backend.repository.LegacyReadStore;
import com.learnspace.backend.security.AccountPrincipal;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@Service
@ConditionalOnProperty(name = "learnspace.legacy.directory")
public class StudentAssessmentService {

    private static final Logger LOGGER = LoggerFactory.getLogger(StudentAssessmentService.class);

    private final LegacyReadStore store;
    private final ObjectProvider<JdbcTemplate> jdbcProvider;

    private final ObjectProvider<PlatformTransactionManager> transactionManager;

    public StudentAssessmentService(LegacyReadStore store, ObjectProvider<JdbcTemplate> jdbcProvider,
                                    ObjectProvider<PlatformTransactionManager> transactionManager) {
        this.store = store;
        this.jdbcProvider = jdbcProvider;
        this.transactionManager = transactionManager;
    }

    public Result<List<JsonNode>> examResults(AccountPrincipal account) {
        List<JsonNode> results = own(store.read(EXAM_RESULTS), account).stream()
                .sorted(Comparator.comparing(
                        (JsonNode result) -> result.path("submitted_at").asText(""),
                        Comparator.reverseOrder()))
                .toList();
        return new Result<>(true, results);
    }

    public synchronized ExamResultSaveResponse submitExamResult(AccountPrincipal account, JsonNode body) {
        BigDecimal score = finiteNumber(body == null ? null : body.get("score"));
        BigDecimal totalPoints = finiteNumber(body == null ? null : body.get("totalPoints"));
        Integer timeTakenSeconds = integer(body == null ? null : body.get("timeTakenSeconds"));
        JsonNode requestAnswers = body == null ? null : body.get("answers");
        if (score == null || totalPoints == null || totalPoints.compareTo(BigDecimal.ZERO) <= 0
                || totalPoints.compareTo(new BigDecimal("999.99")) > 0
                || score.compareTo(BigDecimal.ZERO) < 0 || score.compareTo(totalPoints) > 0
                || timeTakenSeconds == null || timeTakenSeconds < 0 || timeTakenSeconds > 3600
                || requestAnswers == null || !requestAnswers.isArray()
                || requestAnswers.size() < 1 || requestAnswers.size() > 100) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "The practice exam result is invalid.");
        }

        ArrayNode answers = JsonNodeFactory.instance.arrayNode();
        BigDecimal awardedPoints = BigDecimal.ZERO;
        int correctAnswers = 0;
        for (JsonNode answer : requestAnswers) {
            if (!validAnswer(answer, totalPoints)) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "The practice exam answers are invalid.");
            }
            BigDecimal points = finiteNumber(answer.get("points"));
            awardedPoints = awardedPoints.add(points);
            if (answer.path("correct").booleanValue()) {
                correctAnswers++;
            }
            ObjectNode normalized = JsonNodeFactory.instance.objectNode();
            normalized.set("question", answer.get("question"));
            normalized.set("userAnswer", answer.get("userAnswer"));
            normalized.set("correctAnswer", answer.get("correctAnswer"));
            normalized.set("correct", answer.get("correct"));
            normalized.set("points", JsonNodeFactory.instance.numberNode(points));
            answers.add(normalized);
        }
        if (awardedPoints.subtract(score).abs().compareTo(new BigDecimal("0.01")) > 0) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "The score does not match the answer summary.");
        }

        BigDecimal percentage = score.multiply(BigDecimal.valueOf(100))
                .divide(totalPoints, 2, RoundingMode.HALF_UP);
        Instant submittedAt = Instant.now();
        ObjectNode result = JsonNodeFactory.instance.objectNode();
        result.put("id", submittedAt.toEpochMilli());
        result.put("user_id", account.id());
        result.put("user_email", account.email().toLowerCase(Locale.ROOT));
        result.put("student_name", account.name());
        result.put("exam_name", "Distance Education Practice Exam");
        result.set("score", JsonNodeFactory.instance.numberNode(score));
        result.set("total_points", JsonNodeFactory.instance.numberNode(totalPoints));
        result.put("total_questions", answers.size());
        result.put("correct_answers", correctAnswers);
        result.put("wrong_answers", answers.size() - correctAnswers);
        result.set("percentage", JsonNodeFactory.instance.numberNode(percentage));
        result.put("time_taken_seconds", timeTakenSeconds);
        result.set("answers", answers);
        result.put("verified", false);
        result.put("score_source", "browser-calculated");
        result.put("submitted_at", submittedAt.toString());
        if (store.usesPostgresPracticeResults()) {
            int correct = correctAnswers;
            new TransactionTemplate(transactionManager.getObject()).executeWithoutResult(transaction -> {
                List<JsonNode> results = new ArrayList<>(store.readForUpdate(EXAM_RESULTS));
                long maxId = results.stream().mapToLong(item -> item.path("id").asLong(0)).max().orElse(0);
                result.put("id", Math.max(submittedAt.toEpochMilli(), Math.addExact(maxId, 1)));
                mirrorExamSubmission(account, score, answers.size(), correct, percentage, timeTakenSeconds);
                results.add(result);
                store.write(EXAM_RESULTS, results);
            });
            return new ExamResultSaveResponse(true, "Practice result saved.", result);
        }
        mirrorExamSubmission(account, score, answers.size(), correctAnswers, percentage, timeTakenSeconds);

        List<JsonNode> results = new ArrayList<>(store.read(EXAM_RESULTS));
        results.add(result);
        store.write(EXAM_RESULTS, results);
        return new ExamResultSaveResponse(true, "Practice result saved.", result);
    }

    public Result<List<JsonNode>> certificates(AccountPrincipal account) {
        return new Result<>(true, own(store.read(CERTIFICATES), account));
    }

    @Transactional
    public synchronized CertificateIssue issueCertificate(AccountPrincipal account, JsonNode requestedCourseId) {
        long courseId = validCourseId(requestedCourseId);
        JsonNode course = store.read(COURSES).stream()
                .filter(item -> hasId(item, courseId))
                .filter(item -> !Set.of("pending", "rejected").contains(item.path("status").asText("")))
                .findFirst()
                .orElse(null);
        JsonNode enrollment = own(store.read(ENROLLMENTS), account).stream()
                .filter(item -> hasId(item, "course_id", courseId))
                .findFirst()
                .orElse(null);
        if (course == null || enrollment == null) {
            throw new ApiException(HttpStatus.NOT_FOUND, "Course enrollment not found.");
        }
        BigDecimal progress = number(enrollment.path("progress"));
        boolean completed = "completed".equals(enrollment.path("status").asText())
                || (progress != null && progress.compareTo(BigDecimal.valueOf(100)) >= 0);
        if (!completed) {
            throw new ApiException(HttpStatus.CONFLICT, "Complete the course before requesting its certificate.");
        }

        List<JsonNode> certificates = new ArrayList<>(store.readForUpdate(CERTIFICATES));
        for (JsonNode existing : certificates) {
            if (hasId(existing, "course_id", courseId)
                    && LegacyRecords.belongsTo(existing, "user_id", "user_email", account)) {
                return new CertificateIssue(false, existing);
            }
        }

        ObjectNode certificate = JsonNodeFactory.instance.objectNode();
        certificate.put("id", nextCertificateId(certificates));
        certificate.put("user_id", account.id());
        certificate.put("user_email", account.email().toLowerCase(Locale.ROOT));
        certificate.put("course_id", courseId);
        if (course.has("title")) {
            certificate.set("course_title", course.get("title"));
        }
        certificate.put("student_name", account.name());
        certificate.put("certificate_id", "OE-" + account.id() + "-" + courseId);
        certificate.put("issued_at", Instant.now().toString());
        certificates.add(certificate);
        store.write(CERTIFICATES, certificates);
        return new CertificateIssue(true, certificate);
    }

    public Result<JsonNode> certificate(AccountPrincipal account, String requestedCourseId) {
        long courseId = validCourseId(requestedCourseId);
        JsonNode certificate = own(store.read(CERTIFICATES), account).stream()
                .filter(item -> hasId(item, "course_id", courseId))
                .findFirst()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Issued certificate not found."));
        return new Result<>(true, certificate);
    }

    private void mirrorExamSubmission(
            AccountPrincipal account, BigDecimal score, int totalQuestions, int correctAnswers,
            BigDecimal percentage, int timeTakenSeconds) {
        JdbcTemplate jdbc = jdbcProvider.getIfAvailable();
        if (jdbc == null) {
            return;
        }
        try {
            jdbc.update("""
                    INSERT INTO exam_submissions
                      (user_id, student_name, student_email, score, total_questions, correct_answers,
                       wrong_answers, percentage, time_taken_seconds)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """,
                    account.id(), account.name(), account.email().toLowerCase(Locale.ROOT),
                    score, totalQuestions, correctAnswers, totalQuestions - correctAnswers,
                    percentage, timeTakenSeconds);
        } catch (DataAccessException exception) {
            if (store.usesPostgresPracticeResults()) {
                throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "Practice result storage is temporarily unavailable.");
            }
            LOGGER.warn("PostgreSQL exam result persistence failed; the JSON result remains the API record.");
        }
    }

    private static List<JsonNode> own(List<JsonNode> records, AccountPrincipal account) {
        return records.stream()
                .filter(item -> LegacyRecords.belongsTo(item, "user_id", "user_email", account))
                .toList();
    }

    private static boolean validAnswer(JsonNode answer, BigDecimal totalPoints) {
        if (answer == null || !answer.isObject()
                || !validText(answer.get("question")) || !validText(answer.get("userAnswer"))
                || !validText(answer.get("correctAnswer")) || !answer.path("correct").isBoolean()) {
            return false;
        }
        BigDecimal points = finiteNumber(answer.get("points"));
        return points != null && points.compareTo(BigDecimal.ZERO) >= 0 && points.compareTo(totalPoints) <= 0;
    }

    private static boolean validText(JsonNode value) {
        return value != null && value.isTextual() && value.textValue().length() <= 1000;
    }

    private static BigDecimal finiteNumber(JsonNode value) {
        return number(value);
    }

    private static Integer integer(JsonNode value) {
        BigDecimal number = finiteNumber(value);
        if (number == null || number.stripTrailingZeros().scale() > 0) {
            return null;
        }
        try {
            return number.intValueExact();
        } catch (ArithmeticException exception) {
            return null;
        }
    }

    private static boolean hasId(JsonNode record, long id) {
        return hasId(record, "id", id);
    }

    private static boolean hasId(JsonNode record, String field, long id) {
        BigDecimal value = number(record.path(field));
        return value != null && value.compareTo(BigDecimal.valueOf(id)) == 0;
    }

    private static long validCourseId(JsonNode value) {
        BigDecimal id = finiteNumber(value);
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

    private static long nextCertificateId(List<JsonNode> certificates) {
        long maxId = 0;
        for (JsonNode certificate : certificates) {
            BigDecimal id = number(certificate.path("id"));
            if (id == null || id.stripTrailingZeros().scale() > 0) {
                throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE,
                        "Application data is temporarily unavailable.");
            }
            try {
                maxId = Math.max(maxId, id.longValueExact());
            } catch (ArithmeticException exception) {
                throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE,
                        "Application data is temporarily unavailable.");
            }
        }
        if (maxId >= 9_007_199_254_740_991L) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "Application data is temporarily unavailable.");
        }
        return maxId + 1;
    }
}
