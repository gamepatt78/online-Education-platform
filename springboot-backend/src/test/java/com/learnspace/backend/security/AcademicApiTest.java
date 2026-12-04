package com.learnspace.backend.security;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.learnspace.backend.entity.User;
import com.learnspace.backend.repository.PaymentRepository;
import com.learnspace.backend.repository.UserRepository;
import io.jsonwebtoken.Jwts;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Base64;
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
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest(properties = {
        "spring.autoconfigure.exclude=org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration,"
                + "org.springframework.boot.autoconfigure.orm.jpa.HibernateJpaAutoConfiguration,"
                + "org.springframework.boot.autoconfigure.flyway.FlywayAutoConfiguration",
        "learnspace.cors.allowed-origins=http://localhost:5000",
        "learnspace.security.jwt.secret=local-student-read-test-secret-32-bytes"
})
@AutoConfigureMockMvc
class AcademicApiTest {

    private static final String STUDENT_EMAIL = "student.academic@example.test";
    private static final String ADMIN_EMAIL = "admin.academic@example.test";
    private static final String JWT_SECRET = "local-student-read-test-secret-32-bytes";
    private static final Path LEGACY_DIRECTORY = createLegacyFixtures();
    private static final Path IMAGE_DIRECTORY = createImageDirectory();

    @MockitoBean
    private UserRepository users;

    @MockitoBean
    private PaymentRepository payments;

    @Autowired
    private MockMvc mockMvc;

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("learnspace.legacy.directory", LEGACY_DIRECTORY::toString);
        registry.add("learnspace.monitor.images-dir", IMAGE_DIRECTORY::toString);
    }

    @AfterAll
    static void removeFixtures() throws IOException {
        deleteFiles(LEGACY_DIRECTORY);
        deleteFiles(IMAGE_DIRECTORY);
    }

    @BeforeEach
    void resetFixtures() throws IOException {
        Files.writeString(LEGACY_DIRECTORY.resolve("feedback.json"), "[]");
        Files.writeString(LEGACY_DIRECTORY.resolve("admissions.json"), "[]");
        Files.writeString(LEGACY_DIRECTORY.resolve("exam_logs.json"), "[]");
        try (var files = Files.list(IMAGE_DIRECTORY)) {
            for (Path file : files.toList()) {
                Files.deleteIfExists(file);
            }
        }
    }

    @Test
    void acceptsValidStudentFeedbackAndRejectsInvalidRatings() throws Exception {
        mockAccount("student", STUDENT_EMAIL);
        String token = token(41, STUDENT_EMAIL, "student");

        mockMvc.perform(post("/api/feedback")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"subject":"  Course feedback ","feedback":"  Helpful lessons. ","rating":5}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.message").value("Feedback submitted successfully!"));

        String feedback = Files.readString(LEGACY_DIRECTORY.resolve("feedback.json"));
        org.junit.jupiter.api.Assertions.assertTrue(feedback.contains("Course feedback\\nHelpful lessons."));
        org.junit.jupiter.api.Assertions.assertTrue(feedback.contains(STUDENT_EMAIL));

        mockMvc.perform(post("/submit-feedback")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"subject\":\"Topic\",\"feedback\":\"Text\",\"rating\":6}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(
                        "Enter a subject, a message of up to 2,000 characters, and a rating from 1 to 5."));
    }

    @Test
    void validatesAndStoresPublicAdmissionApplications() throws Exception {
        mockMvc.perform(post("/api/admission")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"fullName":"  Applicant Name ","dob":"2000-02-29","gender":"FEMALE",
                                 "previousDegree":"Bachelor","cgpa":"8.25","yearOfPassing":"2020-06",
                                 "email":" APPLICANT@example.test ","phone":"123456789",
                                 "address":"  1 Main Street "}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.message").value("Admission form submitted successfully!"));

        String admissions = Files.readString(LEGACY_DIRECTORY.resolve("admissions.json"));
        org.junit.jupiter.api.Assertions.assertTrue(admissions.contains("\"fullName\" : \"Applicant Name\""));
        org.junit.jupiter.api.Assertions.assertTrue(admissions.contains("\"gender\" : \"female\""));
        org.junit.jupiter.api.Assertions.assertTrue(admissions.contains("\"email\" : \"applicant@example.test\""));
        org.junit.jupiter.api.Assertions.assertTrue(admissions.contains("\"yearOfPassing\" : 2020"));

        mockMvc.perform(post("/submit-admission")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"fullName":"Applicant","dob":"2999-01-01","gender":"other",
                                 "previousDegree":"Degree","email":"a@example.test","phone":"1",
                                 "address":"Somewhere"}
                                """))
                .andExpect(status().isBadRequest());
    }

    @Test
    void storesMonitorEventsAndRestrictsLogHistoryToAdmins() throws Exception {
        mockAccount("student", STUDENT_EMAIL);
        String studentToken = token(41, STUDENT_EMAIL, "student");
        String png = Base64.getEncoder().encodeToString(new byte[] {
                (byte) 137, 80, 78, 71, 13, 10, 26, 10
        });

        mockMvc.perform(post("/api/log")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + studentToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"event\":\"focus lost!\",\"details\":\"tab switch\","
                                + "\"image\":\"data:image/png;base64," + png + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ok"))
                .andExpect(jsonPath("$.message").value("Event logged successfully"))
                .andExpect(jsonPath("$.saved_image").isString());

        try (var files = Files.list(IMAGE_DIRECTORY)) {
            org.junit.jupiter.api.Assertions.assertEquals(1, files.count());
        }

        mockMvc.perform(get("/api/logs")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + studentToken))
                .andExpect(status().isForbidden());

        mockAccount("admin", ADMIN_EMAIL);
        mockMvc.perform(get("/api/logs")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token(99, ADMIN_EMAIL, "admin")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].event").value("focus lost!"))
                .andExpect(jsonPath("$[0].student").value(STUDENT_EMAIL));

        mockAccount("student", STUDENT_EMAIL);
        mockMvc.perform(post("/monitor-event")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + studentToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.saved_image").doesNotExist());
    }

    private void mockAccount(String role, String email) {
        User user = mock(User.class);
        when(user.getId()).thenReturn(role.equals("student") ? 41 : 99);
        when(user.getEmail()).thenReturn(email);
        when(user.getName()).thenReturn("Test User");
        when(user.getRole()).thenReturn(role);
        when(user.getIsActive()).thenReturn(true);
        when(users.findFirstByEmailIgnoreCaseOrderByIdAsc(anyString())).thenReturn(Optional.of(user));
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
            Path directory = Files.createTempDirectory("learnspace-academic-api-");
            Files.writeString(directory.resolve("feedback.json"), "[]");
            Files.writeString(directory.resolve("admissions.json"), "[]");
            Files.writeString(directory.resolve("exam_logs.json"), "[]");
            return directory;
        } catch (IOException exception) {
            throw new ExceptionInInitializerError(exception);
        }
    }

    private static Path createImageDirectory() {
        try {
            return Files.createTempDirectory("learnspace-monitor-images-");
        } catch (IOException exception) {
            throw new ExceptionInInitializerError(exception);
        }
    }

    private static void deleteFiles(Path directory) throws IOException {
        try (var files = Files.list(directory)) {
            for (Path file : files.toList()) {
                Files.deleteIfExists(file);
            }
        }
        Files.deleteIfExists(directory);
    }
}
