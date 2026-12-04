package com.learnspace.backend;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.test.context.TestPropertySource;

@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@EnabledIfSystemProperty(named = "learnspace.postgres.tests", matches = "true")
@TestPropertySource(properties = {
        "spring.datasource.url=${LEARNSPACE_TEST_DB_URL}",
        "spring.datasource.username=${LEARNSPACE_TEST_DB_USER}",
        "spring.datasource.password=${LEARNSPACE_TEST_DB_PASSWORD:}",
        "spring.jpa.hibernate.ddl-auto=validate",
        "spring.flyway.enabled=false",
        "spring.sql.init.mode=never"
})
public @interface PostgresDevelopmentTest {
}
