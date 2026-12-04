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
class TeacherApiTest {

    private static final String TEACHER_EMAIL = "teacher.test@example.test";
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
    void filtersTeacherDashboardCoursesStudentsAndProctorLogsByOwnership() throws Exception {
        mockTeacher();
        String token = token(7, TEACHER_EMAIL, "teacher");

        mockMvc.perform(get("/api/teachers/dashboard").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.total_courses").value(2))
                .andExpect(jsonPath("$.data.published_courses").value(1))
                .andExpect(jsonPath("$.data.pending_courses").value(1))
                .andExpect(jsonPath("$.data.enrolled_students").value(3))
                .andExpect(jsonPath("$.data.submissions_received").value(2))
                .andExpect(jsonPath("$.data.active_exams_monitored").value(2));

        mockMvc.perform(get("/api/teachers/courses").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(2));

        mockMvc.perform(get("/api/teachers/students").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(3));

        mockMvc.perform(get("/api/teachers/proctor-logs").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(2));
    }

    @Test
    void createsCoursesAndAssignmentsWithExistingResponseContracts() throws Exception {
        mockTeacher();
        String token = token(7, TEACHER_EMAIL, "teacher");

        mockMvc.perform(post("/api/teachers/courses")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"title":"  Backend Course ","category":" Computing ",
                                 "level":"Intermediate","duration":"20 hours","description":"Details"}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.message").value("Course created and submitted for Admin approval!"))
                .andExpect(jsonPath("$.data.id").value(4))
                .andExpect(jsonPath("$.data.title").value("Backend Course"))
                .andExpect(jsonPath("$.data.slug").value("backend-course"))
                .andExpect(jsonPath("$.data.status").value("pending"))
                .andExpect(jsonPath("$.data.teacher_email").value(TEACHER_EMAIL));

        mockMvc.perform(post("/api/teachers/courses")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("A title of 1 to 120 characters is required."));

        mockMvc.perform(post("/api/teachers/assignments")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"course_id":1,"title":"  Weekly review ","deadline":"2026-05-01",
                                 "total_marks":50,"description":"  Review the module. "}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.message").value("Assignment published for enrolled students."))
                .andExpect(jsonPath("$.data.id").value(21))
                .andExpect(jsonPath("$.data.course_title").value("Owned published"))
                .andExpect(jsonPath("$.data.title").value("Weekly review"))
                .andExpect(jsonPath("$.data.description").value("Review the module."))
                .andExpect(jsonPath("$.data.total_marks").value(50));

        mockMvc.perform(post("/api/teachers/assignments")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"course_id":3,"title":"Not owned","total_marks":10}
                                """))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Course not found."));
    }

    @Test
    void loadsAndSavesTheCompleteAttendanceRosterForOwnedCourses() throws Exception {
        mockTeacher();
        String token = token(7, TEACHER_EMAIL, "teacher");

        mockMvc.perform(get("/api/teachers/attendance")
                        .param("course_id", "1")
                        .param("date", "2026-03-04")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.course_title").value("Owned published"))
                .andExpect(jsonPath("$.data.records.length()").value(2))
                .andExpect(jsonPath("$.data.records[0].name").value("Alice Student"))
                .andExpect(jsonPath("$.data.records[0].status").value("present"))
                .andExpect(jsonPath("$.data.records[1].status").value("absent"));

        mockMvc.perform(post("/api/teachers/attendance")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"course_id":1,"date":"2026-03-04","records":[
                                  {"student_id":501,"user_email":"alice@example.test","status":"late","remarks":"  Arrived late "},
                                  {"student_id":502,"user_email":"bob@example.test","status":"present","remarks":""}
                                ]}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("Attendance saved successfully."))
                .andExpect(jsonPath("$.data.id").value(100))
                .andExpect(jsonPath("$.data.records[0].status").value("late"))
                .andExpect(jsonPath("$.data.records[0].remarks").value("Arrived late"));

        mockMvc.perform(post("/api/teachers/attendance")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"course_id":1,"date":"2026-03-04","records":[
                                  {"student_id":501,"user_email":"alice@example.test","status":"present","remarks":""}
                                ]}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Attendance must include every enrolled student."));

        mockMvc.perform(get("/api/teachers/attendance")
                        .param("course_id", "3")
                        .param("date", "2026-03-04")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Course not found."));
    }

    @Test
    void buildsTeacherReportsAndValidatesDateRanges() throws Exception {
        mockTeacher();
        String token = token(7, TEACHER_EMAIL, "teacher");

        mockMvc.perform(get("/api/teachers/reports")
                        .param("start_date", "2026-03-01")
                        .param("end_date", "2026-03-31")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total_attendance_records").value(2))
                .andExpect(jsonPath("$.data.attendance_rate").value(50))
                .andExpect(jsonPath("$.data.assignment_count").value(2))
                .andExpect(jsonPath("$.data.assignment_completion_rate").value(33))
                .andExpect(jsonPath("$.data.average_score").value(75))
                .andExpect(jsonPath("$.data.attendance_by_date[0].rate").value(50))
                .andExpect(jsonPath("$.data.attendance_by_course[0].course_title").value("Owned published"))
                .andExpect(jsonPath("$.data.assignment_performance.length()").value(2))
                .andExpect(jsonPath("$.data.assignment_performance[0].expected_submissions").value(2));

        mockMvc.perform(get("/api/teachers/reports")
                        .param("start_date", "2026-04-01")
                        .param("end_date", "2026-03-01")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Report date range is invalid."));
    }

    @Test
    void requiresTeacherRoleForTeacherApis() throws Exception {
        mockMvc.perform(get("/api/teachers/courses"))
                .andExpect(status().isUnauthorized());

        User user = mock(User.class);
        when(user.getId()).thenReturn(41);
        when(user.getEmail()).thenReturn(TEACHER_EMAIL);
        when(user.getName()).thenReturn("Test Student");
        when(user.getRole()).thenReturn("student");
        when(user.getIsActive()).thenReturn(true);
        when(users.findFirstByEmailIgnoreCaseOrderByIdAsc(anyString())).thenReturn(Optional.of(user));
        mockMvc.perform(get("/api/teachers/dashboard")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token(41, TEACHER_EMAIL, "student")))
                .andExpect(status().isForbidden());
    }

    private void mockTeacher() {
        User user = mock(User.class);
        when(user.getId()).thenReturn(7);
        when(user.getEmail()).thenReturn(TEACHER_EMAIL);
        when(user.getName()).thenReturn("Test Teacher");
        when(user.getRole()).thenReturn("teacher");
        when(user.getIsActive()).thenReturn(true);
        when(users.findFirstByEmailIgnoreCaseOrderByIdAsc(anyString())).thenReturn(Optional.of(user));
    }

    private static String token(int id, String email, String role) {
        Instant now = Instant.now();
        return Jwts.builder()
                .claim("id", id)
                .claim("email", email)
                .claim("role", role)
                .claim("name", role.equals("teacher") ? "Test Teacher" : "Test Student")
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plusSeconds(600)))
                .signWith(new SecretKeySpec(JWT_SECRET.getBytes(StandardCharsets.UTF_8), "HmacSHA256"),
                        Jwts.SIG.HS256)
                .compact();
    }

    private static Path createLegacyFixtures() {
        try {
            Path directory = Files.createTempDirectory("learnspace-teacher-api-");
            writeFixtures(directory);
            return directory;
        } catch (IOException exception) {
            throw new ExceptionInInitializerError(exception);
        }
    }

    private static void writeFixtures(Path directory) throws IOException {
        Files.writeString(directory.resolve("courses.json"), """
                [{"id":1,"title":"Owned published","status":"published","teacher_id":7,"teacher_email":"teacher.test@example.test"},
                 {"id":2,"title":"Owned pending","status":"pending","teacher_id":99,"teacher_email":"TEACHER.TEST@example.test"},
                 {"id":3,"title":"Other course","status":"published","teacher_id":7,"teacher_email":"other@example.test"}]
                """);
        Files.writeString(directory.resolve("assignments.json"), """
                [{"id":10,"course_id":1,"course_title":"Owned published","title":"Quiz 1","teacher_id":99},
                 {"id":11,"course_id":2,"course_title":"Owned pending","title":"Quiz 2","teacher_email":"teacher.test@example.test"},
                 {"id":20,"course_id":3,"title":"Other assignment","teacher_id":99}]
                """);
        Files.writeString(directory.resolve("enrollments.json"), """
                [{"id":1,"user_id":501,"user_email":"alice@example.test","course_id":1},
                 {"id":2,"user_id":502,"user_email":"bob@example.test","course_id":1},
                 {"id":3,"user_id":503,"user_email":"carol@example.test","course_id":2},
                 {"id":4,"user_id":504,"user_email":"other@example.test","course_id":3}]
                """);
        Files.writeString(directory.resolve("users.json"), """
                [{"id":501,"email":"alice@example.test","name":"Alice Student"},
                 {"id":502,"email":"bob@example.test","name":"Bob Student"},
                 {"id":503,"email":"carol@example.test","name":"Carol Student"}]
                """);
        Files.writeString(directory.resolve("submissions.json"), """
                [{"id":1,"assignment_id":10,"score":75},
                 {"id":2,"assignment_id":20,"teacher_email":"teacher.test@example.test","score":100}]
                """);
        Files.writeString(directory.resolve("exam_logs.json"), """
                [{"id":1,"course_id":1,"event":"exam-started"},
                 {"id":2,"course_id":3,"teacher_email":"teacher.test@example.test","event":"review"}]
                """);
        Files.writeString(directory.resolve("attendance.json"), """
                [{"id":100,"teacher_id":7,"course_id":1,"course_title":"Owned published","date":"2026-03-04",
                  "records":[
                    {"student_id":502,"user_email":"alice@example.test","name":"Alice Student","status":"present","remarks":""},
                    {"student_id":501,"user_email":"bob@example.test","name":"Bob Student","status":"absent","remarks":""}
                  ]}]
                """);
    }
}
