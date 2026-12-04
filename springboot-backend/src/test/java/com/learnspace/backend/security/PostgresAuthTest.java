package com.learnspace.backend.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.learnspace.backend.PostgresDevelopmentTest;
import com.learnspace.backend.entity.User;
import com.learnspace.backend.repository.UserRepository;
import jakarta.persistence.EntityManager;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Date;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import io.jsonwebtoken.Jwts;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import org.springframework.security.crypto.bcrypt.BCrypt;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest(properties = "learnspace.security.jwt.secret=" + PostgresAuthTest.SECRET)
@AutoConfigureMockMvc
@PostgresDevelopmentTest
@Transactional
class PostgresAuthTest {

    static final String SECRET = "fixture-only-express-spring-shared-secret";
    // Generated with the Express dependencies bcryptjs and jsonwebtoken.
    private static final String EXPRESS_HASH = "$2b$10$6V8WN0Pqj6Yn3ndfsKRVyuKKlqgJmKjQFRNVF1zHUfult31ZBe776";
    private static final String EXPRESS_LONG_HASH = "$2b$10$7jqCgw0YwD.b45s1Kvd2vubo4LD/IdH5eZxvsYe28KwJ1ehwDU4P2";
    private static final String EXPRESS_TOKEN =
            "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJpZCI6MTkwMDAwMDAwMSwiZW1haWwiOiJFeHByZXNzLkxlZ2FjeUBleGFtcGxlLnRlc3QiLCJyb2xlIjoic3R1ZGVudCIsIm5hbWUiOiJFeHByZXNzIExlZ2FjeSIsImlhdCI6MTcwMDAwMDAwMCwiZXhwIjo0MTAyNDQ0ODAwfQ.3etAac1gHpigKePt9KnDiSblq4daxBVRMnDnC9csRBc";
    private static final String LEGACY_EMAIL = "Express.Legacy@example.test";
    private static final Path LEGACY_DIRECTORY = createLegacyDirectory();

    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper json;
    @Autowired private UserRepository users;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private EntityManager entityManager;
    @Autowired private JwtService jwt;

    @DynamicPropertySource
    static void legacyDirectory(DynamicPropertyRegistry registry) {
        registry.add("learnspace.legacy.directory", LEGACY_DIRECTORY::toString);
    }

    @BeforeEach
    void resetLegacyUsers() throws IOException {
        Files.writeString(LEGACY_DIRECTORY.resolve("users.json"), "[]");
    }

    @AfterAll
    static void removeLegacyDirectory() throws IOException {
        try (var files = Files.list(LEGACY_DIRECTORY)) {
            for (Path file : files.toList()) {
                Files.deleteIfExists(file);
            }
        }
        Files.deleteIfExists(LEGACY_DIRECTORY);
    }

    @Test
    void registersStudentAndLogsInThroughBothContracts() throws Exception {
        ObjectNode form = registration("  New.Student@example.test  ").put("role", "admin");
        submit("/register", form)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.user.designation").value("Student"))
                .andExpect(jsonPath("$.user.role").value("student"))
                .andExpect(jsonPath("$.user.email").value("new.student@example.test"))
                .andExpect(jsonPath("$.user.password_hash").doesNotExist())
                .andExpect(jsonPath("$.token").doesNotExist());
        var stored = users.findFirstByEmailIgnoreCaseOrderByIdAsc("new.student@example.test").orElseThrow();
        assertThat(stored.getPasswordHash()).startsWith("$2a$10$");
        assertThat(Files.readString(LEGACY_DIRECTORY.resolve("users.json")))
                .contains("\"email\" : \"new.student@example.test\"", "\"password_hash\"");
        submit("/api/auth/register", registration("NEW.STUDENT@example.test"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("An account with this email already exists."));
        ResultActions result = login("/api/auth/login", "NEW.STUDENT@example.test", "new-test-password")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.user.id").value(stored.getId()));
        String token = json.readTree(result.andReturn().getResponse().getContentAsString()).path("token").asText();
        var claims = jwt.verify(token);
        assertThat(claims.get("id")).isEqualTo(stored.getId());
        assertThat(claims.get("email")).isEqualTo(stored.getEmail());
        assertThat(claims.get("name")).isEqualTo(stored.getName());
        assertThat(claims.get("role")).isEqualTo("student");
        assertThat(claims.getExpiration().toInstant()).isEqualTo(claims.getIssuedAt().toInstant().plusSeconds(604800));
        login("/login", stored.getEmail(), "new-test-password").andExpect(status().isOk());
        login("/api/admin/login", stored.getEmail(), "new-test-password").andExpect(status().isForbidden());
    }

    @Test
    void persistsInactiveTeacherAndHonorsLaterActivation() throws Exception {
        String email = "new.teacher@example.test";
        ObjectNode form = registration(email).put("designation", " Lecturer ");
        form.putArray("degrees").addObject().put("degree", " MSc ").put("university", " University ").put("year", "2020");
        submit("/api/auth/register-teacher", form)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.user.role").value("teacher"))
                .andExpect(jsonPath("$.user.is_active").value(false))
                .andExpect(jsonPath("$.user.designation").doesNotExist());
        var teacher = users.findFirstByEmailIgnoreCaseOrderByIdAsc(email).orElseThrow();
        assertThat(teacher.getQualifications().path(0).path("degree").asText()).isEqualTo("MSc");
        assertThat(teacher.getQualifications().path(0).path("year").isIntegralNumber()).isTrue();
        login("/api/auth/login", email, "new-test-password").andExpect(status().isUnauthorized());

        User admin = users.saveAndFlush(new User("Approval Admin", "approval.admin@example.test",
                "fixture-only", "9876543210", null, "Administrator", "admin", true,
                com.fasterxml.jackson.databind.node.JsonNodeFactory.instance.arrayNode()));
        String adminToken = "Bearer " + jwt.issue(admin);
        mvc.perform(get("/api/admin/teachers").header(HttpHeaders.AUTHORIZATION, adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].email").value(email))
                .andExpect(jsonPath("$.data[0].password_hash").doesNotExist());
        mvc.perform(post("/api/admin/teachers/toggle-status")
                        .header(HttpHeaders.AUTHORIZATION, adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"id\":" + teacher.getId() + "}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.is_active").value(true));
        assertThat(Files.readString(LEGACY_DIRECTORY.resolve("users.json"))).contains("\"is_active\" : true");
        entityManager.flush();
        entityManager.clear();
        var approvedTeacher = users.findById(teacher.getId()).orElseThrow();
        assertThat(approvedTeacher.getIsActive()).isTrue();
        assertThat(BCrypt.checkpw("new-test-password", approvedTeacher.getPasswordHash())).isTrue();
        login("/api/auth/login", email, "new-test-password")
                .andExpect(status().isOk()).andExpect(jsonPath("$.user.designation").value("Lecturer"));
    }

    @Test
    void rejectsEmailAlreadyPresentInLegacyUsers() throws Exception {
        Files.writeString(LEGACY_DIRECTORY.resolve("users.json"), """
                [{"id":77,"name":"Legacy Teacher","email":"json-only@example.test","role":"teacher",
                  "is_active":false,"qualifications":[]}]
                """);
        ObjectNode form = registration("JSON-ONLY@example.test").put("designation", "Instructor");

        submit("/api/auth/register-teacher", form)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("An account with this email already exists."));

        assertThat(users.findFirstByEmailIgnoreCaseOrderByIdAsc("json-only@example.test")).isEmpty();
    }

    @Test
    void verifiesExpressHashAndTokenAndReloadsAccountForAuthorization() throws Exception {
        seedLegacy("student", EXPRESS_HASH);
        login("/login", LEGACY_EMAIL.toLowerCase(java.util.Locale.ROOT), "express-test-password")
                .andExpect(status().isOk()).andExpect(jsonPath("$.user.email").value(LEGACY_EMAIL));
        login("/login", LEGACY_EMAIL, "wrong-password").andExpect(status().isUnauthorized());
        mvc.perform(get("/api/students/profile"))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.success").value(false));
        mvc.perform(get("/api/students/profile").header(HttpHeaders.AUTHORIZATION, "Bearer " + EXPRESS_TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.email").value(LEGACY_EMAIL));
        mvc.perform(get("/api/teachers/dashboard").header(HttpHeaders.AUTHORIZATION, EXPRESS_TOKEN))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("Access denied. Requires one of roles: [teacher]"));
        mvc.perform(get("/api/students/profile").header(HttpHeaders.AUTHORIZATION, "Bearer invalid"))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.message").value("Invalid or expired token."));
        String expired = Jwts.builder().claim("id", 1900000001).claim("email", LEGACY_EMAIL)
                .claim("role", "student").expiration(Date.from(Instant.now().minusSeconds(10)))
                .signWith(new SecretKeySpec(SECRET.getBytes(StandardCharsets.UTF_8), "HmacSHA256"), Jwts.SIG.HS256)
                .compact();
        mvc.perform(get("/api/students/profile").header(HttpHeaders.AUTHORIZATION, "Bearer " + expired))
                .andExpect(status().isForbidden());
        jdbc.update("UPDATE users SET role = 'teacher' WHERE email = ?", LEGACY_EMAIL);
        entityManager.clear();
        mvc.perform(get("/api/students/profile").header(HttpHeaders.AUTHORIZATION, EXPRESS_TOKEN))
                .andExpect(status().isUnauthorized());
        jdbc.update("UPDATE users SET role = 'student', is_active = false WHERE email = ?", LEGACY_EMAIL);
        entityManager.clear();
        mvc.perform(get("/api/students/profile").header(HttpHeaders.AUTHORIZATION, EXPRESS_TOKEN))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void acceptsLegacyLongPasswordsAndPreservesAdminContract() throws Exception {
        seedLegacy("admin", EXPRESS_LONG_HASH);
        login("/api/admin/login", LEGACY_EMAIL, "a".repeat(71) + "é-tail")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("Admin authentication successful."))
                .andExpect(jsonPath("$.user.role").value("admin"))
                .andExpect(jsonPath("$.user.designation").value("Administrator"));
        login("/api/admin/login", LEGACY_EMAIL, "wrong").andExpect(status().isUnauthorized());
    }

    @Test
    void rejectsInvalidRegistrationAndPreservesResetResponse() throws Exception {
        submit("/api/auth/register", registration("bad@example.test").put("dob", "2001-02-29"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.message").value("Enter a valid date of birth."));
        submit("/api/auth/register", registration("bad@example.test").put("password", "é".repeat(37)))
                .andExpect(status().isBadRequest());
        submit("/api/auth/register", registration("bad@example.test").putNull("confirmPassword"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.message").value("Passwords do not match."));
        ObjectNode teacher = registration("bad@example.test").put("designation", "Teacher");
        teacher.putArray("degrees").addObject().put("degree", "MSc").put("year", 2020);
        submit("/api/auth/register-teacher", teacher).andExpect(status().isBadRequest());
        submit("/api/auth/login", json.createObjectNode().put("email", true).put("password", "guess"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.success").value(false));
        login("/api/admin/login", "", "").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Email and password are required."));
        for (String path : new String[]{"/api/auth/forgot-password", "/forgot-password"}) {
            mvc.perform(post(path)).andExpect(status().isNotImplemented())
                    .andExpect(jsonPath("$.success").value(false))
                    .andExpect(jsonPath("$.message").value("Password reset is unavailable because email delivery is not configured."));
        }
    }

    private void seedLegacy(String role, String hash) {
        jdbc.update("INSERT INTO users (id, name, email, role, password_hash, designation) VALUES (?, ?, ?, ?, ?, NULL)",
                1900000001, "Express Legacy", LEGACY_EMAIL, role, hash);
    }

    private ObjectNode registration(String email) {
        return json.createObjectNode().put("name", "Test User").put("email", email).put("phone", "9876543210")
                .put("dob", "2000-02-29").put("password", "new-test-password");
    }

    private ResultActions login(String path, String email, String password) throws Exception {
        return submit(path, json.createObjectNode().put("email", email).put("password", password));
    }

    private ResultActions submit(String path, ObjectNode body) throws Exception {
        return mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(body)));
    }

    private static Path createLegacyDirectory() {
        try {
            return Files.createTempDirectory("learnspace-postgres-auth-");
        } catch (IOException exception) {
            throw new ExceptionInInitializerError(exception);
        }
    }
}
