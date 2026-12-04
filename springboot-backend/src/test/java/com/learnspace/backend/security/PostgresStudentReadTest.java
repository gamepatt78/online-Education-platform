package com.learnspace.backend.security;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.learnspace.backend.PostgresDevelopmentTest;
import com.learnspace.backend.entity.User;
import com.learnspace.backend.repository.UserRepository;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

@SpringBootTest(properties = {
        "learnspace.security.jwt.secret=local-student-api-integration-fixture-only",
        "learnspace.forms.postgres=true"
})
@AutoConfigureMockMvc
@PostgresDevelopmentTest
@Transactional
class PostgresStudentReadTest {

    private static final String STUDENT = "student-read-api@example.test";
    private static Path legacyDirectory;

    @Autowired private MockMvc mvc;
    @Autowired private JwtService jwt;
    @Autowired private UserRepository users;
    @Autowired private EntityManager entityManager;
    @Autowired private JdbcTemplate jdbc;

    @DynamicPropertySource
    static void fixtures(DynamicPropertyRegistry registry) throws IOException {
        Path directory = Files.createTempDirectory("learnspace-student-fixtures-");
        legacyDirectory = directory;
        directory.toFile().deleteOnExit();
        write(directory, "courses", """
                [{"id":1,"title":"Published","status":"published"},{"id":2,"status":"pending"},
                 {"id":3,"status":"rejected"}]
                """);
        write(directory, "enrollments", """
                [{"id":1,"course_id":"1","user_email":"STUDENT-READ-API@example.test","progress":50},
                 {"id":2,"course_id":2,"user_email":"another@example.test","progress":100}]
                """);
        write(directory, "assignments", """
                [{"id":10,"course_id":1},{"id":11,"course_id":"1"},{"id":20,"course_id":2}]
                """);
        write(directory, "submissions", """
                [{"assignment_id":"10","user_email":"student-read-api@example.test"},
                 {"assignment_id":11,"user_email":"another@example.test"}]
                """);
        write(directory, "quizzes", """
                [{"course_id":1,"deadline":"2099-04-01"},{"course_id":1,"deadline":"2000-04-01"}]
                """);
        write(directory, "notifications", """
                [{"target":"all"},{"target":"STUDENT-READ-API@example.test"},{"target":"another@example.test"}]
                """);
        registry.add("learnspace.legacy.directory", directory::toString);
    }

    @Test
    void readsCatalogAndDashboardWithExistingShapesAndStudentOwnership() throws Exception {
        User student = createUser(STUDENT, "student");
        String token = "Bearer " + jwt.issue(student);
        mvc.perform(get("/api/students/courses").header(HttpHeaders.AUTHORIZATION, token))
                .andExpect(status().isOk()).andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].title").value("Published"))
                .andExpect(jsonPath("$.enrollments.length()").value(1))
                .andExpect(jsonPath("$.enrollments[0].id").value(1));
        mvc.perform(get("/api/students/dashboard").header(HttpHeaders.AUTHORIZATION, token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.enrolled_courses_count").value(1))
                .andExpect(jsonPath("$.data.completed_courses_count").value(0))
                .andExpect(jsonPath("$.data.ongoing_courses_count").value(1))
                .andExpect(jsonPath("$.data.certificates_earned_count").value(0))
                .andExpect(jsonPath("$.data.pending_assignments_count").value(1))
                .andExpect(jsonPath("$.data.upcoming_quizzes_count").value(1))
                .andExpect(jsonPath("$.data.pending_activities_count").value(2))
                .andExpect(jsonPath("$.data.notifications.length()").value(2))
                .andExpect(jsonPath("$.data.recent_courses.length()").value(2));

        User other = createUser("another@example.test", "student");
        mvc.perform(get("/api/students/courses").header(HttpHeaders.AUTHORIZATION, "Bearer " + jwt.issue(other)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.enrollments[0].id").value(2));
    }

    @Test
    void requiresTheStudentRoleAndValidToken() throws Exception {
        User teacher = createUser("teacher-read-api@example.test", "teacher");
        mvc.perform(get("/api/students/dashboard")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/students/dashboard").header(HttpHeaders.AUTHORIZATION, "Bearer invalid"))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/students/courses").header(HttpHeaders.AUTHORIZATION, "Bearer " + jwt.issue(teacher)))
                .andExpect(status().isForbidden());
    }

    @Test
    void updatesOnlyTheAuthenticatedStudentProfileInPostgres() throws Exception {
        User student = createUser(STUDENT, "student");
        String token = "Bearer " + jwt.issue(student);

        mvc.perform(get("/api/students/profile").header(HttpHeaders.AUTHORIZATION, token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.name").value("Student Read Fixture"))
                .andExpect(jsonPath("$.data.email").value(STUDENT))
                .andExpect(jsonPath("$.data.dob").value("2000-01-01"));

        mvc.perform(put("/api/students/profile")
                        .header(HttpHeaders.AUTHORIZATION, token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"Updated Fixture","phone":"9876543210","dob":"2001-02-03",
                                 "designation":"Learner"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.name").value("Updated Fixture"))
                .andExpect(jsonPath("$.data.phone").value("9876543210"))
                .andExpect(jsonPath("$.data.dob").value("2001-02-03"))
                .andExpect(jsonPath("$.data.designation").value("Learner"));

        users.flush();
        entityManager.clear();
        User updated = users.findById(student.getId()).orElseThrow();
        assertEquals("Updated Fixture", updated.getName());
        assertEquals("9876543210", updated.getPhone());
        assertEquals(LocalDate.of(2001, 2, 3), updated.getDob());
        assertEquals("Learner", updated.getDesignation());
    }

    @Test
    void readsOnlyTheStudentsPaymentsAndLegacyCourseEnrollments() throws Exception {
        User student = createUser(STUDENT, "student");
        jdbc.update("""
                INSERT INTO payments
                    (user_id, plan_name, amount, currency, payment_method, transaction_id, status)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                """,
                student.getId(), "Integration plan", new BigDecimal("44.75"), "USD", "card",
                "student-billing-" + java.util.UUID.randomUUID(), "completed");
        String token = "Bearer " + jwt.issue(student);

        mvc.perform(get("/api/students/billing").header(HttpHeaders.AUTHORIZATION, token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.billingProfile.studentId").value(student.getId()))
                .andExpect(jsonPath("$.data.registeredCourses.length()").value(1))
                .andExpect(jsonPath("$.data.registeredCourses[0].title").value("Published"))
                .andExpect(jsonPath("$.data.summary.amountPaid").value(44.75))
                .andExpect(jsonPath("$.data.summary.amountPaidCurrency").value("USD"))
                .andExpect(jsonPath("$.data.transactions[0].status").value("paid"))
                .andExpect(jsonPath("$.data.paymentProviderConfigured").value(false));
    }

    @Test
    void persistsAcademicSubmissionsAndMonitoringLogsInPostgres() throws Exception {
        User student = createUser(STUDENT, "student");
        User admin = createUser("admin-read-api@example.test", "admin");
        String studentToken = "Bearer " + jwt.issue(student);

        mvc.perform(post("/api/feedback")
                        .header(HttpHeaders.AUTHORIZATION, studentToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"subject":"Database feedback","feedback":"Persisted feedback","rating":5}
                                """))
                .andExpect(status().isOk());
        assertEquals(1, jdbc.queryForObject(
                "SELECT COUNT(*) FROM feedback WHERE email = ? AND feedback_text = ?",
                Integer.class, STUDENT, "Database feedback\nPersisted feedback"));

        mvc.perform(post("/api/admission")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"fullName":"Database Applicant","dob":"2000-02-29","gender":"other",
                                 "previousDegree":"Bachelor","cgpa":"3.85","yearOfPassing":"2020-05",
                                 "email":"database-applicant@example.test","phone":"1234567890","address":"Test address"}
                                """))
                .andExpect(status().isOk());
        assertEquals(1, jdbc.queryForObject(
                "SELECT COUNT(*) FROM admissions WHERE email = ? AND full_name = ? AND cgpa = ? AND year_of_passing = ?",
                Integer.class, "database-applicant@example.test", "Database Applicant", new BigDecimal("3.85"), 2020));
        org.junit.jupiter.api.Assertions.assertFalse(Files.exists(legacyDirectory.resolve("admissions.json")));
        org.junit.jupiter.api.Assertions.assertFalse(Files.exists(legacyDirectory.resolve("feedback.json")));
        mvc.perform(get("/api/admin/reports").header(HttpHeaders.AUTHORIZATION, "Bearer " + jwt.issue(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.admissions_count").value(1))
                .andExpect(jsonPath("$.data.feedback_count").value(1));

        mvc.perform(post("/api/log")
                        .header(HttpHeaders.AUTHORIZATION, studentToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"event":"postgres-integration-check","details":"Database monitor event"}
                                """))
                .andExpect(status().isOk());
        assertEquals(1, jdbc.queryForObject(
                "SELECT COUNT(*) FROM exam_logs WHERE student = ? AND event = ? AND details = ?",
                Integer.class, STUDENT, "postgres-integration-check", "Database monitor event"));
        mvc.perform(get("/api/logs").header(HttpHeaders.AUTHORIZATION, "Bearer " + jwt.issue(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.event == 'postgres-integration-check')]").isNotEmpty());

        mvc.perform(post("/api/students/exam-results")
                        .header(HttpHeaders.AUTHORIZATION, studentToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"score":8,"totalPoints":10,"timeTakenSeconds":30,
                                 "answers":[{"question":"Q1","userAnswer":"A","correctAnswer":"A",
                                 "correct":true,"points":8}]}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.verified").value(false))
                .andExpect(jsonPath("$.data.score_source").value("browser-calculated"));
        assertEquals(1, jdbc.queryForObject(
                """
                SELECT COUNT(*) FROM exam_submissions
                WHERE user_id = ? AND student_email = ? AND score = ? AND total_questions = 1
                  AND correct_answers = 1 AND wrong_answers = 0 AND time_taken_seconds = 30
                  AND percentage = ? AND exam_id IS NULL
                """,
                Integer.class, student.getId(), STUDENT, new BigDecimal("8.00"), new BigDecimal("80.00")));
    }

    private User createUser(String email, String role) {
        return users.saveAndFlush(new User("Student Read Fixture", email, "fixture-only",
                "9876543210", LocalDate.of(2000, 1, 1), "Fixture", role,
                true, JsonNodeFactory.instance.arrayNode()));
    }

    private static void write(Path directory, String name, String body) throws IOException {
        Path file = Files.writeString(directory.resolve(name + ".json"), body);
        file.toFile().deleteOnExit();
    }
}
