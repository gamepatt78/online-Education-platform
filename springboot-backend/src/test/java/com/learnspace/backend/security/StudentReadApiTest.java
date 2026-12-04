package com.learnspace.backend.security;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.learnspace.backend.entity.Payment;
import com.learnspace.backend.entity.User;
import com.learnspace.backend.repository.PaymentRepository;
import com.learnspace.backend.repository.UserRepository;
import io.jsonwebtoken.Jwts;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Date;
import java.util.List;
import java.util.Optional;
import java.util.TimeZone;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest(properties = {
        "spring.autoconfigure.exclude=org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration,"
                + "org.springframework.boot.autoconfigure.orm.jpa.HibernateJpaAutoConfiguration,"
                + "org.springframework.boot.autoconfigure.flyway.FlywayAutoConfiguration",
        "learnspace.cors.allowed-origins=http://localhost:5000",
        "learnspace.security.jwt.secret=local-student-read-test-secret-32-bytes"
})
@AutoConfigureMockMvc
class StudentReadApiTest {

    private static final String STUDENT_EMAIL = "student.read@example.test";
    private static final String JWT_SECRET = "local-student-read-test-secret-32-bytes";
    private static final Path LEGACY_DIRECTORY = createLegacyFixtures();

    @MockitoBean
    private UserRepository users;

    @MockitoBean
    private PaymentRepository payments;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @DynamicPropertySource
    static void legacyDataDirectory(DynamicPropertyRegistry registry) {
        registry.add("learnspace.legacy.directory", LEGACY_DIRECTORY::toString);
    }

    @AfterAll
    static void removeFixtures() throws IOException {
        try (var files = Files.list(LEGACY_DIRECTORY)) {
            for (Path file : files.toList()) {
                Files.deleteIfExists(file);
            }
        }
        Files.deleteIfExists(LEGACY_DIRECTORY);
    }

    @BeforeEach
    void resetLegacyFixtures() throws IOException {
        writeLegacyFixtures();
    }

    @Test
    void returnsStudentCatalogAndDashboardInExpressResponseShape() throws Exception {
        mockStudent("student");
        String token = token(41, STUDENT_EMAIL, "student");

        mockMvc.perform(get("/api/students/courses").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.length()").value(2))
                .andExpect(jsonPath("$.data[0].title").value("Published course"))
                .andExpect(jsonPath("$.enrollments.length()").value(2))
                .andExpect(jsonPath("$.enrollments[0].id").value(1))
                .andExpect(jsonPath("$.enrollments[1].id").value(2));

        mockMvc.perform(get("/api/students/dashboard").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.enrolled_courses_count").value(2))
                .andExpect(jsonPath("$.data.completed_courses_count").value(1))
                .andExpect(jsonPath("$.data.ongoing_courses_count").value(1))
                .andExpect(jsonPath("$.data.pending_assignments_count").value(2))
                .andExpect(jsonPath("$.data.upcoming_quizzes_count").value(2))
                .andExpect(jsonPath("$.data.pending_activities_count").value(4))
                .andExpect(jsonPath("$.data.notifications.length()").value(2))
                .andExpect(jsonPath("$.data.recent_courses.length()").value(3));
    }

    @Test
    void enrollsOnceAndPersistsTheExpressCompatibleRecord() throws Exception {
        mockStudent("student");
        String token = token(41, STUDENT_EMAIL, "student");

        mockMvc.perform(post("/api/students/enroll")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"courseId\":4}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.message").value("Successfully enrolled in Available course!"))
                .andExpect(jsonPath("$.data.id").value(4))
                .andExpect(jsonPath("$.data.user_id").value(41))
                .andExpect(jsonPath("$.data.user_email").value(STUDENT_EMAIL))
                .andExpect(jsonPath("$.data.course_id").value(4))
                .andExpect(jsonPath("$.data.status").value("active"));

        mockMvc.perform(post("/api/students/enroll")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"courseId\":4}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Already enrolled in this course."));

        mockMvc.perform(post("/api/students/enroll")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"courseId\":2}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Course not found."));

        mockMvc.perform(post("/api/students/enroll")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"courseId\":0}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("A valid courseId is required."));
    }

    @Test
    void returnsStudentProgressForOwnedCoursesOnly() throws Exception {
        mockStudent("student");
        String token = token(41, STUDENT_EMAIL, "student");

        mockMvc.perform(get("/api/students/progress/1")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.courseId").value(1))
                .andExpect(jsonPath("$.data.progress").value(50))
                .andExpect(jsonPath("$.data.completed").value(false));

        mockMvc.perform(get("/api/students/progress/2")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.progress").value(100))
                .andExpect(jsonPath("$.data.completed").value(true));

        mockMvc.perform(get("/api/students/progress/3")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Enrollment not found."));

        mockMvc.perform(get("/api/students/progress/not-a-course")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("A valid courseId is required."));
    }

    @Test
    void listsAndPersistsBrowserScoredExamResultsForTheAuthenticatedStudent() throws Exception {
        mockStudent("student");
        String token = token(41, STUDENT_EMAIL, "student");

        mockMvc.perform(get("/api/students/exam-results")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].id").value(10));

        mockMvc.perform(post("/api/students/exam-results")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"score":8,"totalPoints":10,"timeTakenSeconds":30,
                                 "answers":[{"question":"Q1","userAnswer":"A","correctAnswer":"A",
                                 "correct":true,"points":8}]}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.message").value("Practice result saved."))
                .andExpect(jsonPath("$.data.user_id").value(41))
                .andExpect(jsonPath("$.data.user_email").value(STUDENT_EMAIL))
                .andExpect(jsonPath("$.data.score").value(8))
                .andExpect(jsonPath("$.data.total_points").value(10))
                .andExpect(jsonPath("$.data.percentage").value(80))
                .andExpect(jsonPath("$.data.verified").value(false))
                .andExpect(jsonPath("$.data.score_source").value("browser-calculated"));

        mockMvc.perform(post("/api/students/exam-results")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"score":9,"totalPoints":10,"timeTakenSeconds":30,
                                 "answers":[{"question":"Q1","userAnswer":"A","correctAnswer":"A",
                                 "correct":true,"points":8}]}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("The score does not match the answer summary."));

        mockMvc.perform(get("/api/students/exam-results")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(2))
                .andExpect(jsonPath("$.data[0].score").value(8));
    }

    @Test
    void issuesCertificatesOnlyForCompletedOwnedCoursesAndReusesExistingCertificate() throws Exception {
        mockStudent("student");
        String token = token(41, STUDENT_EMAIL, "student");

        mockMvc.perform(post("/api/students/certificates")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"courseId\":1}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message")
                        .value("Complete the course before requesting its certificate."));

        Files.writeString(LEGACY_DIRECTORY.resolve("enrollments.json"), """
                [{"id":1,"user_id":41,"user_email":"other@example.test","course_id":1,
                  "progress":100,"status":"active"}]
                """);

        mockMvc.perform(post("/api/students/certificates")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"courseId\":1}"))
                .andExpect(status().isNotFound());

        Files.writeString(LEGACY_DIRECTORY.resolve("enrollments.json"), """
                [{"id":1,"user_id":41,"course_id":1,"progress":100,"status":"active"}]
                """);

        mockMvc.perform(post("/api/students/certificates")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"courseId\":1}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.user_id").value(41))
                .andExpect(jsonPath("$.data.course_id").value(1))
                .andExpect(jsonPath("$.data.course_title").value("Published course"))
                .andExpect(jsonPath("$.data.certificate_id").value("OE-41-1"));

        mockMvc.perform(post("/api/students/certificates")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"courseId\":1}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.certificate_id").value("OE-41-1"));

        mockMvc.perform(get("/api/students/certificate/1")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.course_id").value(1));

        mockMvc.perform(get("/api/students/certificate/3")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Issued certificate not found."));
    }

    @Test
    void loadsAndUpdatesTheAuthenticatedStudentProfile() throws Exception {
        User user = profileStudent();
        String token = token(41, STUDENT_EMAIL, "student");

        mockMvc.perform(get("/api/students/profile")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.id").value(41))
                .andExpect(jsonPath("$.data.name").value("Test Student"))
                .andExpect(jsonPath("$.data.email").value(STUDENT_EMAIL))
                .andExpect(jsonPath("$.data.dob").value("2000-01-01"))
                .andExpect(jsonPath("$.data.designation").value("Student"));

        mockMvc.perform(put("/api/students/profile")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"Updated Student","phone":"9876543210","dob":"2001-02-03",
                                 "designation":"Learner"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.message").value("Profile updated successfully."))
                .andExpect(jsonPath("$.data.name").value("Updated Student"))
                .andExpect(jsonPath("$.data.phone").value("9876543210"))
                .andExpect(jsonPath("$.data.dob").value("2001-02-03"))
                .andExpect(jsonPath("$.data.designation").value("Learner"));

        org.junit.jupiter.api.Assertions.assertEquals("Updated Student", user.getName());
        org.junit.jupiter.api.Assertions.assertEquals(LocalDate.of(2001, 2, 3), user.getDob());
        JsonNode legacyUsers = objectMapper.readTree(
                Files.readString(LEGACY_DIRECTORY.resolve("users.json")));
        org.junit.jupiter.api.Assertions.assertEquals(1, legacyUsers.size());
        org.junit.jupiter.api.Assertions.assertEquals("Updated Student", legacyUsers.get(0).path("name").asText());
        org.junit.jupiter.api.Assertions.assertEquals("9876543210", legacyUsers.get(0).path("phone").asText());
        org.junit.jupiter.api.Assertions.assertEquals("2001-02-03", legacyUsers.get(0).path("dob").asText());
        org.junit.jupiter.api.Assertions.assertEquals("Learner", legacyUsers.get(0).path("designation").asText());
    }

    @Test
    void serializesProfileDateWithoutApplyingJvmTimezoneOffset() throws Exception {
        profileStudent();
        String token = token(41, STUDENT_EMAIL, "student");
        TimeZone originalTimeZone = TimeZone.getDefault();

        try {
            for (String timeZone : List.of("UTC", "Asia/Kolkata", "America/Los_Angeles")) {
                TimeZone.setDefault(TimeZone.getTimeZone(timeZone));
                mockMvc.perform(get("/api/students/profile")
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.data.dob").value("2000-01-01"));
            }
        } finally {
            TimeZone.setDefault(originalTimeZone);
        }
    }

    @Test
    void validatesStudentProfileUpdatesAndRequiresStudentRole() throws Exception {
        profileStudent();
        String token = token(41, STUDENT_EMAIL, "student");

        mockMvc.perform(put("/api/students/profile")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"Student","phone":"123","dob":"2001-02-03",
                                 "designation":"Learner"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message")
                        .value("Phone number must be a 10-digit Indian mobile number starting with 6, 7, 8, or 9."));

        mockMvc.perform(put("/api/students/profile")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"Student","phone":"9876543210","dob":"2999-02-03",
                                 "designation":"Learner"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message")
                        .value("Enter a valid date of birth that is not in the future."));

        mockStudent("teacher");
        mockMvc.perform(get("/api/students/profile")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token(42, STUDENT_EMAIL, "teacher")))
                .andExpect(status().isForbidden());
    }

    @Test
    void returnsBillingFromOwnedEnrollmentsAndNormalizedPaymentRows() throws Exception {
        mockStudent("student");
        List<Payment> paymentRows = List.of(
                payment(10, "Course plan", "125.50", "usd", "completed"),
                payment(11, "Second plan", "74.50", "USD", "paid"),
                payment(12, "Pending plan", "500.00", "EUR", "pending"));
        when(payments.findForStudent(41)).thenReturn(paymentRows);

        mockMvc.perform(get("/api/students/billing")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token(41, STUDENT_EMAIL, "student")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.billingProfile.studentId").value(41))
                .andExpect(jsonPath("$.data.billingProfile.email").value(STUDENT_EMAIL))
                .andExpect(jsonPath("$.data.registeredCourses.length()").value(2))
                .andExpect(jsonPath("$.data.registeredCourses[0].title").value("Published course"))
                .andExpect(jsonPath("$.data.registeredCourses[1].title").value("Pending course"))
                .andExpect(jsonPath("$.data.summary.amountPaid").value(200))
                .andExpect(jsonPath("$.data.summary.amountPaidCurrency").value("USD"))
                .andExpect(jsonPath("$.data.paymentProviderConfigured").value(false))
                .andExpect(jsonPath("$.data.paymentUnavailableMessage")
                        .value("Online payment is currently unavailable. Please contact the administrator for assistance."))
                .andExpect(jsonPath("$.data.transactions[0].status").value("paid"))
                .andExpect(jsonPath("$.data.transactions[2].status").value("pending"));
    }

    @Test
    void protectsStudentReadsByRoleAndToken() throws Exception {
        mockMvc.perform(get("/api/students/courses"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("Access denied. No token provided."));

        mockMvc.perform(post("/api/students/enroll")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"courseId\":4}"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/api/students/exam-results"))
                .andExpect(status().isUnauthorized());

        mockStudent("teacher");
        mockMvc.perform(get("/api/students/dashboard")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token(42, STUDENT_EMAIL, "teacher")))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/students/certificates")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token(42, STUDENT_EMAIL, "teacher")))
                .andExpect(status().isForbidden());
    }

    private void mockStudent(String role) {
        User user = mock(User.class);
        when(user.getId()).thenReturn(role.equals("student") ? 41 : 42);
        when(user.getEmail()).thenReturn(STUDENT_EMAIL);
        when(user.getName()).thenReturn("Test Student");
        when(user.getRole()).thenReturn(role);
        when(user.getIsActive()).thenReturn(true);
        when(users.findFirstByEmailIgnoreCaseOrderByIdAsc(anyString())).thenReturn(Optional.of(user));
    }

    private User profileStudent() {
        User user = new User("Test Student", STUDENT_EMAIL, "password-hash", "9876543210",
                LocalDate.of(2000, 1, 1), "Student", "student", true,
                JsonNodeFactory.instance.arrayNode());
        ReflectionTestUtils.setField(user, "id", 41);
        when(users.findFirstByEmailIgnoreCaseOrderByIdAsc(anyString())).thenReturn(Optional.of(user));
        return user;
    }

    private static Payment payment(int id, String plan, String amount, String currency, String status) {
        Payment payment = mock(Payment.class);
        when(payment.getId()).thenReturn(id);
        when(payment.getPlanName()).thenReturn(plan);
        when(payment.getAmount()).thenReturn(new BigDecimal(amount));
        when(payment.getCurrency()).thenReturn(currency);
        when(payment.getPaymentMethod()).thenReturn("card");
        when(payment.getTransactionId()).thenReturn("test-transaction-" + id);
        when(payment.getStatus()).thenReturn(status);
        when(payment.getCreatedAt()).thenReturn(Instant.parse("2026-01-01T00:00:00Z"));
        return payment;
    }

    private static String token(int id, String email, String role) {
        Instant now = Instant.now();
        return Jwts.builder()
                .claim("id", id)
                .claim("email", email)
                .claim("role", role)
                .claim("name", "Test Student")
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plusSeconds(600)))
                .signWith(new SecretKeySpec(JWT_SECRET.getBytes(StandardCharsets.UTF_8), "HmacSHA256"),
                        Jwts.SIG.HS256)
                .compact();
    }

    private static Path createLegacyFixtures() {
        try {
            Path directory = Files.createTempDirectory("learnspace-student-read-api-");
            writeLegacyFixtures(directory);
            return directory;
        } catch (IOException exception) {
            throw new ExceptionInInitializerError(exception);
        }
    }

    private void writeLegacyFixtures() throws IOException {
        writeLegacyFixtures(LEGACY_DIRECTORY);
    }

    private static void writeLegacyFixtures(Path directory) throws IOException {
        Files.writeString(directory.resolve("users.json"), """
                [{"id":41,"name":"Test Student","email":"student.read@example.test",
                  "password_hash":"password-hash","phone":"9876543210","dob":"2000-01-01",
                  "designation":"Student","role":"student","is_active":true,"qualifications":[]}]
                """);
        Files.writeString(directory.resolve("courses.json"), """
                [{"id":1,"title":"Published course","status":"published"},
                 {"id":2,"title":"Pending course","status":"pending"},
                 {"id":3,"title":"Rejected course","status":"rejected"},
                 {"id":4,"title":"Available course","status":"published"}]
                """);
        Files.writeString(directory.resolve("enrollments.json"), """
                [{"id":1,"user_id":41,"course_id":1,
                  "progress":50,"status":"active"},
                 {"id":2,"user_id":42,"user_email":"STUDENT.READ@example.test","course_id":2,
                  "progress":100,"status":"active"},
                 {"id":3,"user_id":41,"user_email":"other@example.test","course_id":1,
                  "progress":25,"status":"active"}]
                """);
        Files.writeString(directory.resolve("certificates.json"), "[]");
        Files.writeString(directory.resolve("exam_results.json"), """
                [{"id":10,"user_id":41,"score":5,"submitted_at":"2026-01-01T00:00:00Z"},
                 {"id":11,"user_id":41,"user_email":"another@example.test","score":9,"submitted_at":"2026-01-02T00:00:00Z"}]
                """);
        Files.writeString(directory.resolve("assignments.json"), """
                [{"id":10,"course_id":1},{"id":11,"course_id":1},{"id":20,"course_id":2}]
                """);
        Files.writeString(directory.resolve("submissions.json"), """
                [{"assignment_id":10,"user_id":41}]
                """);
        Files.writeString(directory.resolve("quizzes.json"), """
                [{"course_id":1,"deadline":"2099-04-01"},
                 {"course_id":1,"deadline":"2000-04-01"},
                 {"course_id":2,"deadline":"2099-04-01"}]
                """);
        Files.writeString(directory.resolve("notifications.json"), """
                [{"target":"all"},{"target":"STUDENT.READ@example.test"},
                 {"target":"another@example.test"}]
                """);
    }
}
