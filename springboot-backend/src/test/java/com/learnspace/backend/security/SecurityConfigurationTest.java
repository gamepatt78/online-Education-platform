package com.learnspace.backend.security;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import com.learnspace.backend.repository.UserRepository;
import com.learnspace.backend.repository.PaymentRepository;

@SpringBootTest(properties = {
        "spring.autoconfigure.exclude=org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration,"
                + "org.springframework.boot.autoconfigure.orm.jpa.HibernateJpaAutoConfiguration,"
                + "org.springframework.boot.autoconfigure.flyway.FlywayAutoConfiguration",
        "learnspace.cors.allowed-origins=http://localhost:5000",
        "learnspace.security.jwt.secret=only-a-test-secret-for-security-configuration"
})
@AutoConfigureMockMvc
class SecurityConfigurationTest {

    private static final Path LEGACY_DIRECTORY = createLegacyDirectory();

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
    static void removeLegacyDirectory() throws IOException {
        Files.deleteIfExists(LEGACY_DIRECTORY);
    }

    @Test
    void exposesHealthWithoutComponentDetails() throws Exception {
        mockMvc.perform(get("/actuator/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"))
                .andExpect(jsonPath("$.components").doesNotExist());
    }

    @Test
    void deniesUnimplementedApplicationRoutes() throws Exception {
        mockMvc.perform(get("/api/unknown"))
                .andExpect(status().isForbidden());
    }

    @Test
    void acceptsPreflightOnlyForConfiguredOrigin() throws Exception {
        mockMvc.perform(options("/api/auth/login")
                        .header("Origin", "http://localhost:5000")
                        .header("Access-Control-Request-Method", "POST"))
                .andExpect(status().isOk());

        mockMvc.perform(options("/api/auth/login")
                        .header("Origin", "https://untrusted.example")
                        .header("Access-Control-Request-Method", "POST"))
                .andExpect(status().isForbidden());
    }

    private static Path createLegacyDirectory() {
        try {
            return Files.createTempDirectory("learnspace-security-config-test-");
        } catch (IOException exception) {
            throw new ExceptionInInitializerError(exception);
        }
    }
}
