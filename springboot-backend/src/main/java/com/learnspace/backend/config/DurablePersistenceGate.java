package com.learnspace.backend.config;

import java.util.List;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "learnspace.persistence.require-postgres", havingValue = "true")
class DurablePersistenceGate {

    private static final List<String> REQUIRED_SETTINGS = List.of(
            "settings", "courses", "enrollments", "attendance", "certificates",
            "monitor", "users", "extras", "practice-results", "forms");

    @Bean
    ApplicationRunner durableSchemaValidation(DataSource dataSource, Environment environment) {
        return args -> {
            List<String> disabled = REQUIRED_SETTINGS.stream()
                    .map(module -> "learnspace." + module + ".postgres")
                    .filter(property -> !environment.getProperty(property, Boolean.class, false))
                    .toList();
            if (!disabled.isEmpty()) {
                throw new IllegalStateException("PostgreSQL persistence must be enabled for: " + disabled);
            }
            Flyway.configure().dataSource(dataSource).load().validate();
        };
    }
}
