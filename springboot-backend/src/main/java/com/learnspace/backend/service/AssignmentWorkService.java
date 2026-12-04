package com.learnspace.backend.service;

import static com.learnspace.backend.repository.LegacyReadStore.Dataset.ASSIGNMENTS;
import static com.learnspace.backend.repository.LegacyReadStore.Dataset.COURSES;
import static com.learnspace.backend.repository.LegacyReadStore.Dataset.ENROLLMENTS;

import com.fasterxml.jackson.databind.JsonNode;
import com.learnspace.backend.exception.ApiException;
import com.learnspace.backend.repository.LegacyReadStore;
import com.learnspace.backend.security.AccountPrincipal;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

@Service
public class AssignmentWorkService {
    private final ObjectProvider<JdbcTemplate> database;
    private final LegacyReadStore store;

    public AssignmentWorkService(ObjectProvider<JdbcTemplate> database, LegacyReadStore store) {
        this.database = database;
        this.store = store;
    }

    public List<JsonNode> list(AccountPrincipal student) {
        var enrollments = store.read(ENROLLMENTS).stream()
                .filter(record -> owns(record, "user_id", "user_email", student))
                .map(record -> LegacyRecords.number(record.path("course_id"))).toList();
        return store.read(ASSIGNMENTS).stream().filter(AssignmentWorkService::published)
                .filter(row -> enrollments.contains(LegacyRecords.number(row.path("course_id")))).toList();
    }

    public List<Map<String, Object>> ownWork(AccountPrincipal student) {
        return jdbc().queryForList("""
                SELECT assignment_id, submission_text, submitted_at, grade, feedback, graded_at, EXISTS (SELECT 1 FROM assignment_attachments a WHERE a.assignment_id = assignment_work.assignment_id AND a.student_id = assignment_work.student_id) AS has_attachment
                FROM assignment_work WHERE student_id = ? ORDER BY submitted_at DESC
                """, student.id());
    }

    public void submit(AccountPrincipal student, long assignment, String text) {
        if (text == null || text.isBlank() || text.length() > 20000) throw invalid("Enter up to 20,000 characters.");
        JsonNode row = list(student).stream().filter(item -> hasId(item, "id", assignment))
                .findFirst().orElseThrow(AssignmentWorkService::missing);
        String deadline = row.path("deadline").asText("");
        if (!deadline.isBlank()) {
            try {
                if (LocalDate.now(ZoneOffset.UTC).isAfter(LocalDate.parse(deadline))) {
                    throw new ApiException(HttpStatus.CONFLICT, "The assignment deadline has passed.");
                }
            } catch (DateTimeParseException exception) {
                throw new ApiException(HttpStatus.CONFLICT, "The assignment has an invalid deadline.");
            }
        }
        if (jdbc().update("""
                INSERT INTO assignment_work (assignment_id, student_id, submission_text) VALUES (?, ?, ?)
                ON CONFLICT DO NOTHING
                """, assignment, student.id(), text.strip()) != 1) {
            throw new ApiException(HttpStatus.CONFLICT, "You have already submitted this assignment.");
        }
    }

    public List<Map<String, Object>> review(AccountPrincipal teacher, long assignment) {
        staffAssignment(teacher, assignment);
        return jdbc().queryForList("""
                SELECT w.student_id, u.name AS student_name, w.submission_text, w.submitted_at, w.grade, w.feedback, w.graded_at, EXISTS (SELECT 1 FROM assignment_attachments a WHERE a.assignment_id = w.assignment_id AND a.student_id = w.student_id) AS has_attachment
                FROM assignment_work w JOIN users u ON u.id = w.student_id
                WHERE w.assignment_id = ? ORDER BY w.submitted_at
                """, assignment);
    }

    public void grade(AccountPrincipal teacher, long assignment, int student, Integer grade, String feedback) {
        JsonNode row = staffAssignment(teacher, assignment);
        BigDecimal marks = LegacyRecords.number(row.path("total_marks"));
        if (grade == null || grade < 0 || marks == null || BigDecimal.valueOf(grade).compareTo(marks) > 0
                || (feedback != null && feedback.length() > 4000)) {
            throw invalid("Enter a valid grade and feedback of at most 4,000 characters.");
        }
        if (jdbc().update("""
                UPDATE assignment_work SET grade = ?, feedback = ?, graded_at = clock_timestamp()
                WHERE assignment_id = ? AND student_id = ?
                """, grade, feedback, assignment, student) != 1) throw missing();
    }

    JsonNode staffAssignment(AccountPrincipal staff, long id) {
        JsonNode assignment = store.read(ASSIGNMENTS).stream().filter(row -> hasId(row, "id", id))
                .findFirst().orElseThrow(AssignmentWorkService::missing);
        if ("admin".equals(staff.role())) return assignment;
        BigDecimal course = LegacyRecords.number(assignment.path("course_id"));
        if (course == null || store.read(COURSES).stream().noneMatch(row -> course.equals(LegacyRecords.number(row.path("id")))
                && owns(row, "teacher_id", "teacher_email", staff))) throw missing();
        return assignment;
    }

    private static boolean owns(JsonNode row, String id, String email, AccountPrincipal account) {
        return (!row.hasNonNull(id) || hasId(row, id, account.id())) && LegacyRecords.belongsTo(row, id, email, account);
    }

    private static boolean hasId(JsonNode row, String field, long id) {
        BigDecimal actual = LegacyRecords.number(row.path(field));
        return actual != null && actual.compareTo(BigDecimal.valueOf(id)) == 0;
    }

    private static boolean published(JsonNode row) {
        return List.of("open", "published").contains(row.path("status").asText());
    }

    private static ApiException missing() {
        return new ApiException(HttpStatus.NOT_FOUND, "Assignment or submission not found.");
    }

    private static ApiException invalid(String message) {
        return new ApiException(HttpStatus.BAD_REQUEST, message);
    }

    private JdbcTemplate jdbc() {
        JdbcTemplate jdbc = database.getIfAvailable();
        if (jdbc == null) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "Assessment database is unavailable.");
        }
        return jdbc;
    }
}
