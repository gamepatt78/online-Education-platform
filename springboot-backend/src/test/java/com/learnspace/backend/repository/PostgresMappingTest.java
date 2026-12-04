package com.learnspace.backend.repository;

import static org.assertj.core.api.Assertions.assertThat;

import com.learnspace.backend.PostgresDevelopmentTest;
import com.learnspace.backend.entity.User;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import jakarta.persistence.EntityManager;

@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@PostgresDevelopmentTest
class PostgresMappingTest {

    @Autowired private UserRepository users;
    @Autowired private PasswordResetRepository resets;
    @Autowired private EntityManager entityManager;

    @Test
    void validatesAllMappingsAndRoundTripsUserDefaultsJsonAndForeignKey() {
        var qualifications = JsonNodeFactory.instance.arrayNode();
        qualifications.addObject().put("degree", "MSc").put("university", "Test University").put("year", 2020);
        User user = users.saveAndFlush(new User("Mapping Test", "mapping@example.test", "fixture-hash",
                "9876543210", LocalDate.of(1990, 1, 1), "Lecturer", "teacher", false, qualifications));
        int resetId = ((Number) entityManager.createNativeQuery("""
                INSERT INTO password_resets (user_id, email, token, expires_at)
                VALUES (:id, :email, 'mapping-test-token', now()) RETURNING id
                """).setParameter("id", user.getId()).setParameter("email", user.getEmail()).getSingleResult()).intValue();
        entityManager.clear();
        User stored = users.findFirstByEmailIgnoreCaseOrderByIdAsc("MAPPING@example.test").orElseThrow();
        assertThat(stored.getUuid()).isNotNull();
        assertThat(stored.getAvatarUrl()).isEqualTo("/assets/images/pic-1.jpg");
        assertThat(stored.getCreatedAt()).isNotNull();
        assertThat(stored.getIsActive()).isFalse();
        assertThat(stored.getQualifications()).isEqualTo(qualifications);
        assertThat(resets.findById(resetId).orElseThrow().getUser().getId()).isEqualTo(stored.getId());
    }
}
