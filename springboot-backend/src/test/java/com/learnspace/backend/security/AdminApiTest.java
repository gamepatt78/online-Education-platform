package com.learnspace.backend.security;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.learnspace.backend.entity.User;
import com.learnspace.backend.repository.PaymentRepository;
import com.learnspace.backend.repository.UserRepository;
import io.jsonwebtoken.Jwts;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Date;
import java.util.Optional;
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
class AdminApiTest {

    private static final String ADMIN_EMAIL = "admin.test@example.test";
    private static final String JWT_SECRET = "local-student-read-test-secret-32-bytes";
    private static final Path LEGACY_DIRECTORY = createLegacyFixtures();

    @MockitoBean
    private UserRepository users;

    @MockitoBean
    private PaymentRepository payments;

    @Autowired
    private MockMvc mockMvc;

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
    void resetFixtures() throws IOException {
        writeFixtures(LEGACY_DIRECTORY);
    }

    @Test
    void returnsDashboardStatsAndPublicUserLists() throws Exception {
        mockAdmin();
        String token = token(100, ADMIN_EMAIL, "admin");

        mockMvc.perform(get("/api/admin/stats").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.total_students").value(1))
                .andExpect(jsonPath("$.data.total_teachers").value(1))
                .andExpect(jsonPath("$.data.total_courses").value(2))
                .andExpect(jsonPath("$.data.published_courses").value(1))
                .andExpect(jsonPath("$.data.pending_courses").value(1))
                .andExpect(jsonPath("$.data.total_enrollments").value(2))
                .andExpect(jsonPath("$.data.admissions_count").value(1))
                .andExpect(jsonPath("$.data.recent_logs_count").value(1))
                .andExpect(jsonPath("$.data.recent_students[0].email").value("student@example.test"))
                .andExpect(jsonPath("$.data.recent_students[0].password_hash").doesNotExist());

        mockMvc.perform(get("/api/admin/teachers").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].qualifications.length()").value(1))
                .andExpect(jsonPath("$.data[0].password_hash").doesNotExist());

        mockMvc.perform(get("/api/admin/students").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].role").value("student"));
    }

    @Test
    void togglesStudentAndTeacherStatusInJsonAndPostgresAccount() throws Exception {
        mockAdmin();
        User inactiveTeacher = user(8, "Teacher", "teacher@example.test", "teacher", false);
        User activeStudent = user(9, "Student", "student@example.test", "student", true);
        when(users.findById(8)).thenReturn(Optional.of(inactiveTeacher));
        when(users.findById(9)).thenReturn(Optional.of(activeStudent));
        String token = token(100, ADMIN_EMAIL, "admin");

        mockMvc.perform(post("/api/admin/teachers/toggle-status")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"id\":8}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.message").value("Teacher status set to active."))
                .andExpect(jsonPath("$.is_active").value(true));

        mockMvc.perform(post("/api/admin/students/toggle-status")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"id\":9}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("Student status set to inactive."))
                .andExpect(jsonPath("$.is_active").value(false));

        org.junit.jupiter.api.Assertions.assertTrue(inactiveTeacher.getIsActive());
        org.junit.jupiter.api.Assertions.assertFalse(activeStudent.getIsActive());
        verify(users).save(inactiveTeacher);
        verify(users).save(activeStudent);
        String userRecords = Files.readString(LEGACY_DIRECTORY.resolve("users.json"));
        org.junit.jupiter.api.Assertions.assertTrue(userRecords.contains("\"id\" : 8"));
        org.junit.jupiter.api.Assertions.assertTrue(userRecords.contains("\"id\" : 9"));
    }

    @Test
    void protectsAdminEndpointsAndReturnsNotFoundForUnknownUsers() throws Exception {
        mockMvc.perform(get("/api/admin/stats"))
                .andExpect(status().isUnauthorized());

        User student = mock(User.class);
        when(student.getId()).thenReturn(41);
        when(student.getEmail()).thenReturn(ADMIN_EMAIL);
        when(student.getName()).thenReturn("Test Student");
        when(student.getRole()).thenReturn("student");
        when(student.getIsActive()).thenReturn(true);
        when(users.findFirstByEmailIgnoreCaseOrderByIdAsc(anyString())).thenReturn(Optional.of(student));
        mockMvc.perform(get("/api/admin/stats")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token(41, ADMIN_EMAIL, "student")))
                .andExpect(status().isForbidden());

        mockAdmin();
        mockMvc.perform(post("/api/admin/teachers/toggle-status")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token(100, ADMIN_EMAIL, "admin"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"id\":999}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Teacher not found."));
    }

    @Test
    void managesAdminCatalogReportsNotificationsAndSettings() throws Exception {
        mockAdmin();
        String token = token(100, ADMIN_EMAIL, "admin");

        mockMvc.perform(get("/api/admin/courses").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(2));

        mockMvc.perform(post("/api/admin/courses")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"title":"Systems 101","category":"Computing","description":"Intro"}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.message").value("Course created successfully."))
                .andExpect(jsonPath("$.data.id").value(3))
                .andExpect(jsonPath("$.data.status").value("published"))
                .andExpect(jsonPath("$.data.duration").value("10 hours"));

        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put(
                                "/api/admin/courses/2/status")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"published\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("Course status updated to published."))
                .andExpect(jsonPath("$.data.status").value("published"));

        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete(
                                "/api/admin/courses/3")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("Course deleted safely."));

        mockMvc.perform(get("/api/admin/categories").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1));

        mockMvc.perform(post("/api/admin/categories")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Science\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.slug").value("science"))
                .andExpect(jsonPath("$.data.icon").value("fas fa-graduation-cap"));

        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete(
                                "/api/admin/categories/1")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("Category removed."));

        mockMvc.perform(get("/api/admin/enrollments").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(2));

        mockMvc.perform(get("/api/admin/assignments").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1));

        mockMvc.perform(get("/api/admin/reports").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total_users").value(3))
                .andExpect(jsonPath("$.data.average_feedback_rating").value("3.5"));

        mockMvc.perform(get("/api/admin/notifications").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1));

        mockMvc.perform(post("/api/admin/notifications")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"Notice\",\"message\":\"Welcome\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.message").value("Notification broadcasted."))
                .andExpect(jsonPath("$.data.id").value(2))
                .andExpect(jsonPath("$.data.target").value("all"));

        mockMvc.perform(get("/api/admin/settings").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.platform_name").value("Online Education LMS"))
                .andExpect(jsonPath("$.data.registration_open").value(true));

        mockMvc.perform(post("/api/admin/settings")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"platform_name":"  Learnspace  ","support_email":" SUPPORT@example.test ",
                                 "registration_open":false}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.platform_name").value("Learnspace"))
                .andExpect(jsonPath("$.data.support_email").value("support@example.test"))
                .andExpect(jsonPath("$.data.registration_open").value(false));

        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"New Student","email":"new-student@example.test",
                                 "phone":"9876543210","dob":"2000-02-29","password":"valid-password-123"}
                                """))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("Student registration is currently closed."));

        mockMvc.perform(post("/api/admin/settings")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"support_email\":\"not-an-email\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("A valid support email is required."));
    }

    private void mockAdmin() {
        User admin = mock(User.class);
        when(admin.getId()).thenReturn(100);
        when(admin.getEmail()).thenReturn(ADMIN_EMAIL);
        when(admin.getName()).thenReturn("Test Admin");
        when(admin.getRole()).thenReturn("admin");
        when(admin.getIsActive()).thenReturn(true);
        when(users.findFirstByEmailIgnoreCaseOrderByIdAsc(anyString())).thenReturn(Optional.of(admin));
    }

    private static User user(int id, String name, String email, String role, boolean active) {
        User user = new User(name, email, "password-hash", null, null, null, role, active,
                JsonNodeFactory.instance.arrayNode());
        ReflectionTestUtils.setField(user, "id", id);
        return user;
    }

    private static String token(int id, String email, String role) {
        Instant now = Instant.now();
        return Jwts.builder()
                .claim("id", id)
                .claim("email", email)
                .claim("role", role)
                .claim("name", "Test User")
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plusSeconds(600)))
                .signWith(new SecretKeySpec(JWT_SECRET.getBytes(StandardCharsets.UTF_8), "HmacSHA256"),
                        Jwts.SIG.HS256)
                .compact();
    }

    private static Path createLegacyFixtures() {
        try {
            Path directory = Files.createTempDirectory("learnspace-admin-api-");
            writeFixtures(directory);
            return directory;
        } catch (IOException exception) {
            throw new ExceptionInInitializerError(exception);
        }
    }

    private static void writeFixtures(Path directory) throws IOException {
        Files.writeString(directory.resolve("users.json"), """
                [{"id":8,"name":"Teacher","email":"teacher@example.test","role":"teacher","is_active":false,
                  "password_hash":"private","qualifications":[{"degree":"MSc"}],"created_at":"2025-01-01"},
                 {"id":9,"name":"Student","email":"student@example.test","role":"student","is_active":true,
                  "password_hash":"private","qualifications":[],"created_at":"2025-02-01"},
                 {"id":10,"name":"Admin","email":"admin@example.test","role":"admin","is_active":true,
                  "password_hash":"private","qualifications":[]}]
                """);
        Files.writeString(directory.resolve("courses.json"), """
                [{"id":1,"title":"Published","status":"published"},
                 {"id":2,"title":"Pending","status":"pending"}]
                """);
        Files.writeString(directory.resolve("enrollments.json"), """
                [{"id":1,"course_id":1},{"id":2,"course_id":2}]
                """);
        Files.writeString(directory.resolve("admissions.json"), "[{\"id\":1}]");
        Files.writeString(directory.resolve("exam_logs.json"), "[{\"id\":1,\"event\":\"login\"}]");
        Files.writeString(directory.resolve("categories.json"), "[{\"id\":1,\"name\":\"Technology\"}]");
        Files.writeString(directory.resolve("assignments.json"), "[{\"id\":1,\"title\":\"Assignment\"}]");
        Files.writeString(directory.resolve("feedback.json"), """
                [{"rating":4},{"rating":3}]
                """);
        Files.writeString(directory.resolve("notifications.json"), "[{\"id\":1,\"title\":\"Existing\"}]");
        Files.writeString(directory.resolve("settings.json"), "[]");
    }
}
