package com.learnspace.backend.service;

import static com.learnspace.backend.repository.LegacyReadStore.Dataset.COURSES;
import static com.learnspace.backend.repository.LegacyReadStore.Dataset.ENROLLMENTS;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnspace.backend.exception.ApiException;
import com.learnspace.backend.repository.LegacyReadStore;
import com.learnspace.backend.security.AccountPrincipal;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class OfficialExamService {
    private final ObjectProvider<JdbcTemplate> database;
    private final LegacyReadStore store;
    private final ObjectMapper json;

    public OfficialExamService(ObjectProvider<JdbcTemplate> database, LegacyReadStore store, ObjectMapper json) {
        this.database = database;
        this.store = store;
        this.json = json;
    }

    public record Question(String text, List<String> options, Integer correct, Integer marks) {}
    public record CreateExam(Long courseId, String title, String opensAt, String closesAt,
                             Integer durationSeconds, List<Question> questions) {}
    public record Answer(Integer question, Integer option) {}

    public Map<String, Long> create(AccountPrincipal teacher, CreateExam body) {
        if (body == null || body.courseId() == null || body.courseId() < 1 || body.title() == null
                || body.title().isBlank() || body.title().length() > 120 || body.durationSeconds() == null
                || body.durationSeconds() < 1 || body.durationSeconds() > 86400
                || body.questions() == null || body.questions().isEmpty() || body.questions().size() > 100) {
            throw invalid("Enter a title, course, duration and questions.");
        }
        OffsetDateTime opens = parseTime(body.opensAt());
        OffsetDateTime closes = parseTime(body.closesAt());
        if (!closes.isAfter(opens) || !closes.isAfter(now())) throw invalid("Invalid exam window.");
        if (store.read(COURSES).stream().noneMatch(course -> hasId(course, "id", body.courseId())
                && owns(course, "teacher_id", "teacher_email", teacher))) throw missing();
        validateQuestions(body.questions());
        Long id = jdbc().queryForObject("""
                INSERT INTO official_exams (course_id, teacher_id, title, opens_at, closes_at, duration_seconds, questions)
                VALUES (?, ?, ?, ?, ?, ?, ?::jsonb) RETURNING id
                """, Long.class, body.courseId(), teacher.id(), body.title().strip(), opens, closes,
                body.durationSeconds(), json.valueToTree(body.questions()).toString());
        return Map.of("id", id);
    }

    private static void validateQuestions(List<Question> questions) {
        if (questions == null || questions.isEmpty() || questions.size() > 100) {
            throw invalid("Supply between 1 and 100 questions.");
        }
        for (Question question : questions) {
            if (question == null || question.text() == null || question.text().isBlank()
                    || question.text().length() > 2000 || question.options() == null
                    || question.options().size() < 2 || question.options().size() > 10
                    || question.options().stream().anyMatch(option -> option == null || option.isBlank() || option.length() > 500)
                    || question.correct() == null || question.correct() < 0 || question.correct() >= question.options().size()
                    || (question.marks() != null && (question.marks() < 1 || question.marks() > 100))) {
                throw invalid("Invalid question or correct option.");
            }
        }
    }

    @Transactional
    public void editQuestions(AccountPrincipal staff, long id, List<Question> questions) {
        Exam exam = exam(id, true);
        authorizeStaff(staff, exam);
        if (exam.published() || !now().isBefore(exam.closes()) || hasAttempts(id)) {
            throw new ApiException(HttpStatus.CONFLICT, "Questions are locked for this examination.");
        }
        validateQuestions(questions);
        jdbc().update("UPDATE official_exams SET questions = ?::jsonb WHERE id = ?",
                json.valueToTree(questions).toString(), id);
    }

    @Transactional(readOnly = true)
    public Map<String, Object> staffDetails(AccountPrincipal staff, long id) {
        Exam exam = exam(id);
        authorizeStaff(staff, exam);
        var attempts = jdbc().queryForList("""
                SELECT a.student_id, u.name AS student_name, a.started_at, a.expires_at, a.submitted_at, a.score
                FROM official_exam_attempts a JOIN users u ON u.id = a.student_id
                WHERE a.exam_id = ? ORDER BY a.started_at, a.student_id
                """, id);
        return Map.of("questions", exam.questions(), "attempts", attempts, "total", total(exam),
                "editable", attempts.isEmpty() && !exam.published() && now().isBefore(exam.closes()));
    }

    private boolean hasAttempts(long id) {
        return Boolean.TRUE.equals(jdbc().queryForObject(
                "SELECT EXISTS (SELECT 1 FROM official_exam_attempts WHERE exam_id = ?)", Boolean.class, id));
    }

    private static void authorizeStaff(AccountPrincipal staff, Exam exam) {
        if (!"admin".equals(staff.role()) && exam.teacherId() != staff.id()) throw missing();
    }

    public List<Map<String, Object>> studentExams(AccountPrincipal student) {
        return metadata().stream().filter(row -> enrolled(student, ((Number) row.get("course_id")).longValue())).toList();
    }

    public List<Map<String, Object>> staffExams(AccountPrincipal staff) {
        if ("admin".equals(staff.role())) return metadata();
        return metadata().stream().filter(row -> ((Number) row.get("teacher_id")).intValue() == staff.id()).toList();
    }

    private List<Map<String, Object>> metadata() {
        return jdbc().queryForList("""
                SELECT e.id, e.course_id, e.teacher_id, e.title, e.opens_at, e.closes_at,
                       e.duration_seconds, e.published, u.name AS teacher_name
                FROM official_exams e JOIN users u ON u.id = e.teacher_id ORDER BY e.opens_at DESC, e.id DESC
                """);
    }

    @Transactional
    public Map<String, Object> start(AccountPrincipal student, long id) {
        Exam exam = exam(id, true);
        if (!enrolled(student, exam.course())) throw missing();
        OffsetDateTime now = now();
        if (now.isBefore(exam.opens()) || !now.isBefore(exam.closes())) throw invalid("Exam is outside its access window.");
        OffsetDateTime expires = now.plusSeconds(exam.duration());
        if (expires.isAfter(exam.closes())) expires = exam.closes();
        jdbc().update("""
                INSERT INTO official_exam_attempts (exam_id, student_id, started_at, expires_at)
                VALUES (?, ?, ?, ?) ON CONFLICT DO NOTHING
                """, id, student.id(), now, expires);
        Attempt attempt = attempt(student, id);
        ensureOpen(attempt);
        var publicQuestions = json.createArrayNode();
        for (JsonNode question : exam.questions()) {
            publicQuestions.addObject().put("text", question.path("text").asText()).put("marks", marks(question))
                    .set("options", question.path("options"));
        }
        return Map.of("expiresAt", attempt.expires(), "questions", publicQuestions, "answers", attempt.answers());
    }

    @Transactional
    public Map<String, Boolean> answer(AccountPrincipal student, long id, Answer answer) {
        Exam exam = eligible(student, id);
        Attempt attempt = attempt(student, id);
        ensureOpen(attempt);
        if (answer == null || answer.question() == null || answer.option() == null || answer.question() < 0
                || answer.question() >= exam.questions().size() || answer.option() < 0
                || answer.option() >= exam.questions().get(answer.question()).path("options").size()) {
            throw invalid("Invalid answer.");
        }
        jdbc().update("""
                UPDATE official_exam_attempts
                SET answers = jsonb_set(answers, ARRAY[?::text], to_jsonb(?::integer))
                WHERE exam_id = ? AND student_id = ?
                """, answer.question().toString(), answer.option(), id, student.id());
        return Map.of("saved", true);
    }

    @Transactional
    public Map<String, Boolean> submit(AccountPrincipal student, long id) {
        Exam exam = eligible(student, id);
        Attempt attempt = attempt(student, id);
        if (!attempt.submitted()) finish(id, student.id(), exam, attempt);
        return Map.of("submitted", true);
    }

    @Transactional
    public Map<String, Integer> result(AccountPrincipal student, long id) {
        Exam exam = eligible(student, id);
        if (!exam.published()) throw missing();
        Attempt attempt = attempt(student, id);
        int score = attempt.submitted() ? attempt.score() : finish(id, student.id(), exam, attempt);
        return Map.of("score", score, "total", total(exam));
    }

    @Transactional
    public Map<String, Boolean> publish(AccountPrincipal staff, long id) {
        Exam exam = exam(id, true);
        authorizeStaff(staff, exam);
        if (now().isBefore(exam.closes())) throw invalid("Results can be published after the examination closes.");
        var pending = jdbc().query("""
                SELECT student_id, expires_at, answers FROM official_exam_attempts
                WHERE exam_id = ? AND submitted_at IS NULL ORDER BY student_id FOR UPDATE
                """, (row, index) -> Map.entry(row.getInt("student_id"),
                new Attempt(row.getObject("expires_at", OffsetDateTime.class), parse(row.getString("answers")), false, 0)), id);
        pending.forEach(row -> finish(id, row.getKey(), exam, row.getValue()));
        jdbc().update("UPDATE official_exams SET published = true WHERE id = ?", id);
        return Map.of("published", true);
    }

    private int finish(long id, int student, Exam exam, Attempt attempt) {
        int score = 0;
        for (int i = 0; i < exam.questions().size(); i++) {
            JsonNode question = exam.questions().get(i);
            if (attempt.answers().path(Integer.toString(i)).asInt(-1) == question.path("correct").asInt()) {
                score += marks(question);
            }
        }
        jdbc().update("""
                UPDATE official_exam_attempts SET submitted_at = LEAST(clock_timestamp(), expires_at), score = ?
                WHERE exam_id = ? AND student_id = ?
                """, score, id, student);
        return score;
    }

    private static int marks(JsonNode question) {
        return question.path("marks").asInt(1);
    }

    private static int total(Exam exam) {
        int total = 0;
        for (JsonNode question : exam.questions()) total += marks(question);
        return total;
    }

    private record Exam(long course, int teacherId, OffsetDateTime opens, OffsetDateTime closes,
                        int duration, JsonNode questions, boolean published) {}
    private record Attempt(OffsetDateTime expires, JsonNode answers, boolean submitted, int score) {}

    private Exam exam(long id) {
        return exam(id, false);
    }

    private Exam exam(long id, boolean lock) {
        return jdbc().query("SELECT * FROM official_exams WHERE id = ?" + (lock ? " FOR UPDATE" : ""), (row, index) -> new Exam(
                row.getLong("course_id"), row.getInt("teacher_id"), row.getObject("opens_at", OffsetDateTime.class),
                row.getObject("closes_at", OffsetDateTime.class), row.getInt("duration_seconds"),
                parse(row.getString("questions")), row.getBoolean("published")), id).stream().findFirst()
                .orElseThrow(OfficialExamService::missing);
    }

    private Exam eligible(AccountPrincipal student, long id) {
        Exam exam = exam(id);
        if (!enrolled(student, exam.course())) throw missing();
        return exam;
    }

    private Attempt attempt(AccountPrincipal student, long id) {
        return jdbc().query("SELECT * FROM official_exam_attempts WHERE exam_id = ? AND student_id = ? FOR UPDATE",
                (row, index) -> new Attempt(row.getObject("expires_at", OffsetDateTime.class), parse(row.getString("answers")),
                        row.getObject("submitted_at") != null, row.getInt("score")), id, student.id())
                .stream().findFirst().orElseThrow(OfficialExamService::missing);
    }

    private boolean enrolled(AccountPrincipal student, long course) {
        return store.read(ENROLLMENTS).stream().anyMatch(row -> hasId(row, "course_id", course)
                && owns(row, "user_id", "user_email", student));
    }

    private static boolean owns(JsonNode row, String id, String email, AccountPrincipal principal) {
        if (row.hasNonNull(id) && !hasId(row, id, principal.id())) return false;
        return LegacyRecords.belongsTo(row, id, email, principal);
    }

    private static boolean hasId(JsonNode row, String field, long expected) {
        var id = LegacyRecords.number(row.path(field));
        return id != null && id.compareTo(java.math.BigDecimal.valueOf(expected)) == 0;
    }

    private JsonNode parse(String value) {
        try {
            return json.readTree(value);
        } catch (com.fasterxml.jackson.core.JsonProcessingException exception) {
            throw new IllegalStateException("Invalid stored examination document", exception);
        }
    }

    private static OffsetDateTime now() {
        return OffsetDateTime.now(ZoneOffset.UTC);
    }

    private static OffsetDateTime parseTime(String value) {
        if (value == null) throw invalid("Supply an ISO timestamp with a timezone.");
        try {
            return OffsetDateTime.parse(value);
        } catch (DateTimeParseException exception) {
            throw invalid("Supply an ISO timestamp with a timezone.");
        }
    }

    private static void ensureOpen(Attempt attempt) {
        if (attempt.submitted() || !now().isBefore(attempt.expires())) {
            throw new ApiException(HttpStatus.CONFLICT, "The examination attempt is closed.");
        }
    }

    private static ApiException missing() {
        return new ApiException(HttpStatus.NOT_FOUND, "Examination or attempt not found.");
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
