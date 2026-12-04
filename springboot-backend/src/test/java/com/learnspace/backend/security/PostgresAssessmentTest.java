package com.learnspace.backend.security;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.learnspace.backend.PostgresDevelopmentTest;
import com.learnspace.backend.entity.User;
import com.learnspace.backend.repository.UserRepository;
import com.learnspace.backend.service.PrivateObjectStorage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest(properties = {
        "learnspace.security.jwt.secret=synthetic-assessments-only-minimum-length",
        "learnspace.courses.postgres=true", "learnspace.enrollments.postgres=true", "learnspace.extras.postgres=true"
})
@AutoConfigureMockMvc
@PostgresDevelopmentTest
@Transactional
class PostgresAssessmentTest {
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired UserRepository users;
    @Autowired JwtService jwt;
    @Autowired ObjectMapper json;
    @MockitoBean PrivateObjectStorage storage;

    @DynamicPropertySource
    static void dataDirectory(DynamicPropertyRegistry registry) throws Exception {
        Path directory = Files.createTempDirectory("learnspace-assessment-test-");
        registry.add("learnspace.legacy.directory", directory::toString);
    }

    @Test
    void officialExamUsesEligibilityDeadlineServerGradingAndPublication() throws Exception {
        User teacher = user("teacher");
        User student = user("student");
        User stranger = user("student");
        User admin = user("admin");
        User otherTeacher = user("teacher");
        fixtures(teacher, student);
        var now = OffsetDateTime.now();
        String request = json.writeValueAsString(Map.of(
                "courseId", 901, "title", "Synthetic official exam", "opensAt", now.minusMinutes(1).toString(),
                "closesAt", now.plusMinutes(10).toString(), "durationSeconds", 240,
                "questions", List.of(Map.of("text", "2 + 2", "options", List.of("3", "4"), "correct", 1))));
        var created = mvc.perform(post("/api/teachers/official-exams").header("Authorization", auth(teacher))
                        .contentType(MediaType.APPLICATION_JSON).content(request))
                .andExpect(status().isCreated()).andReturn();
        long id = json.readTree(created.getResponse().getContentAsString()).path("id").asLong();
        String exam = "/api/students/official-exams/" + id;
        String teacherQuestions = "/api/teachers/official-exams/" + id + "/questions";
        String adminExam = "/api/admin/official-exams/" + id;
        String revised = """
                [{"text":"New first question","options":["A","B"],"correct":0,"marks":2},
                 {"text":"Updated question","options":["5","4"],"correct":1,"marks":3}]
                """;
        mvc.perform(put(teacherQuestions).header("Authorization", auth(otherTeacher))
                .contentType(MediaType.APPLICATION_JSON).content(revised)).andExpect(status().isNotFound());
        mvc.perform(put(teacherQuestions).header("Authorization", auth(teacher))
                .contentType(MediaType.APPLICATION_JSON).content(revised)).andExpect(status().isNoContent());
        mvc.perform(put(adminExam + "/questions").header("Authorization", auth(admin))
                .contentType(MediaType.APPLICATION_JSON)
                .content("[{\"text\":\"Reordered question\",\"options\":[\"5\",\"4\"],\"correct\":1,\"marks\":3}]"))
                .andExpect(status().isNoContent());
        mvc.perform(post(exam + "/start").header("Authorization", auth(stranger))).andExpect(status().isNotFound());
        mvc.perform(post(exam + "/start").header("Authorization", auth(student)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.questions[0].correct").doesNotExist())
                .andExpect(jsonPath("$.questions[0].marks").value(3))
                .andExpect(jsonPath("$.questions[0].text").value("Reordered question"));
        mvc.perform(put(adminExam + "/questions").header("Authorization", auth(admin))
                .contentType(MediaType.APPLICATION_JSON).content(revised)).andExpect(status().isConflict());
        mvc.perform(get(adminExam).header("Authorization", auth(admin))).andExpect(status().isOk())
                .andExpect(jsonPath("$.editable").value(false)).andExpect(jsonPath("$.attempts.length()").value(1));
        mvc.perform(put(exam + "/answer").header("Authorization", auth(student)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"question\":0,\"option\":1}")).andExpect(status().isOk());
        jdbc.update("UPDATE official_exam_attempts SET expires_at = clock_timestamp() - interval '1 second' WHERE exam_id = ?", id);
        mvc.perform(put(exam + "/answer").header("Authorization", auth(student)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"question\":0,\"option\":0}")).andExpect(status().isConflict());
        for (int i = 0; i < 2; i++) {
            mvc.perform(post(exam + "/submit").header("Authorization", auth(student))).andExpect(status().isOk());
        }
        mvc.perform(get(exam + "/result").header("Authorization", auth(student))).andExpect(status().isNotFound());
        mvc.perform(post("/api/teachers/official-exams/" + id + "/publish").header("Authorization", auth(teacher)))
                .andExpect(status().isBadRequest());
        jdbc.update("UPDATE official_exams SET closes_at = opens_at + interval '1 second' WHERE id = ?", id);
        mvc.perform(post("/api/teachers/official-exams/" + id + "/publish").header("Authorization", auth(teacher)))
                .andExpect(status().isOk());
        mvc.perform(get(exam + "/result").header("Authorization", auth(student)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.score").value(3))
                .andExpect(jsonPath("$.total").value(3));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM official_exam_attempts WHERE exam_id = ?", Integer.class, id));
    }

    @Test
    void assignmentUploadAndEvaluationAreScopedToCourseAndOwner() throws Exception {
        User teacher = user("teacher");
        User student = user("student");
        User other = user("teacher");
        User stranger = user("student");
        User admin = user("admin");
        fixtures(teacher, student);
        String route = "/api/students/assignments/902/submissions";
        String review = "/api/teachers/assignments/902/submissions";
        mvc.perform(post(route).header("Authorization", auth(stranger)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"text\":\"unauthorized\"}")).andExpect(status().isNotFound());
        var bytes = "%PDF-synthetic fixture".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        when(storage.get(any(UUID.class), eq(bytes.length))).thenReturn(bytes);
        mvc.perform(multipart(route).file(new MockMultipartFile("file", "fake.pdf", "application/pdf", bytes))
                .param("text", "Synthetic submission").header("Authorization", auth(student))).andExpect(status().isCreated());
        verify(storage).put(any(UUID.class), eq("application/pdf"), org.mockito.AdditionalMatchers.aryEq(bytes));
        setSnapshot("legacy_submissions", Map.of("assignment_id", "902", "user_email", student.getEmail().toUpperCase(java.util.Locale.ROOT)));
        mvc.perform(get("/api/teachers/dashboard").header("Authorization", auth(teacher)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.submissions_received").value(1))
                .andExpect(jsonPath("$.data.pending_evaluations").value(1));
        mvc.perform(post(route).header("Authorization", auth(student)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"text\":\"duplicate\"}")).andExpect(status().isConflict());
        mvc.perform(get(review).header("Authorization", auth(other))).andExpect(status().isNotFound());
        mvc.perform(get("/api/students/assignments/902/attachment").header("Authorization", auth(stranger)))
                .andExpect(status().isNotFound());
        mvc.perform(get(review + "/" + student.getId() + "/attachment").header("Authorization", auth(teacher)))
                .andExpect(status().isOk()).andExpect(content().bytes(bytes));
        mvc.perform(put(review + "/" + student.getId()).header("Authorization", auth(teacher))
                .contentType(MediaType.APPLICATION_JSON).content("{\"grade\":8,\"feedback\":\"Correct\"}"))
                .andExpect(status().isNoContent());
        mvc.perform(get("/api/students/assignment-work").header("Authorization", auth(student)))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].grade").value(8))
                .andExpect(jsonPath("$[0].feedback").value("Correct"));
        mvc.perform(get("/api/admin/stats").header("Authorization", auth(admin)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.total_submissions").value(1))
                .andExpect(jsonPath("$.data.pending_evaluations").value(0));
    }

    @Test
    void validatesImageAttachmentsAndRejectsExecutableContent() throws Exception {
        User teacher = user("teacher");
        User student = user("student");
        fixtures(teacher, student);
        var png = java.util.Base64.getDecoder().decode(
                "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO/aRGsAAAAASUVORK5CYII=");
        var jpegBuffer = new java.io.ByteArrayOutputStream();
        assertTrue(javax.imageio.ImageIO.write(new java.awt.image.BufferedImage(1, 1,
                java.awt.image.BufferedImage.TYPE_INT_RGB), "jpeg", jpegBuffer));
        byte[] jpeg = jpegBuffer.toByteArray();
        var denied = new MockMultipartFile("file", "fake.png", "image/png",
                "<script>bad</script>".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        mvc.perform(multipart("/api/students/assignments/902/submissions").file(denied)
                .param("text", "Invalid file").header("Authorization", auth(student))).andExpect(status().isBadRequest());
        verify(storage, never()).put(any(), anyString(), any());
        verify(storage, never()).get(any(), anyInt());
        for (int id : List.of(902, 904)) {
            setSnapshot("legacy_assignments", Map.of("id", id, "course_id", 901, "status", "open"));
            byte[] bytes = id == 902 ? png : jpeg;
            String type = id == 902 ? "image/png" : "image/jpeg";
            when(storage.get(any(UUID.class), eq(bytes.length))).thenReturn(bytes);
            mvc.perform(multipart("/api/students/assignments/" + id + "/submissions")
                    .file(new MockMultipartFile("file", "synthetic-image", "application/octet-stream", bytes))
                    .param("text", "Image fixture").header("Authorization", auth(student))).andExpect(status().isCreated());
            verify(storage).put(any(UUID.class), eq(type), org.mockito.AdditionalMatchers.aryEq(bytes));
            mvc.perform(get("/api/students/assignments/" + id + "/attachment").header("Authorization", auth(student)))
                    .andExpect(status().isOk()).andExpect(content().contentType(type)).andExpect(content().bytes(bytes));
        }
    }

    private void fixtures(User teacher, User student) {
        setSnapshot("legacy_courses", Map.of("id", 901, "title", "Synthetic", "teacher_id", teacher.getId()));
        setSnapshot("legacy_enrollments", Map.of("id", 903, "course_id", 901, "user_id", student.getId()));
        setSnapshot("legacy_assignments", Map.of("id", 902, "course_id", 901, "title", "Synthetic",
                "status", "open", "total_marks", 10, "deadline", LocalDate.now(java.time.ZoneOffset.UTC).plusDays(1).toString()));
    }

    private void setSnapshot(String table, Map<String, Object> record) {
        jdbc.update("UPDATE " + table + " SET records = ?::jsonb WHERE id = 1", json.valueToTree(List.of(record)).toString());
    }

    private User user(String role) {
        return users.saveAndFlush(new User("Assessment Fixture", UUID.randomUUID() + "@example.test", "fixture-only",
                "0000000000", LocalDate.of(2000, 1, 1), "Fixture", role, true, JsonNodeFactory.instance.arrayNode()));
    }

    private String auth(User user) {
        return "Bearer " + jwt.issue(user);
    }
}
