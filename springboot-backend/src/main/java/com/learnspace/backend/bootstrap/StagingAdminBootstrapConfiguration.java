package com.learnspace.backend.bootstrap;

import javax.sql.DataSource;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@Configuration(proxyBeanMethods = false)
@Profile("staging-admin-bootstrap")
class StagingAdminBootstrapConfiguration {

    @Bean
    TransactionTemplate stagingAdminTransactionTemplate(DataSource dataSource) {
        return new TransactionTemplate(new DataSourceTransactionManager(dataSource));
    }

    @Bean
    StagingAdminBootstrapService stagingAdminBootstrapService(
            JdbcTemplate jdbcTemplate, TransactionTemplate stagingAdminTransactionTemplate) {
        return new StagingAdminBootstrapService(jdbcTemplate, stagingAdminTransactionTemplate);
    }

    @Bean
    ApplicationRunner stagingAdminBootstrapRunner(StagingAdminBootstrapService service) {
        return arguments -> new StagingAdminBootstrapRunner(service).run();
    }
}
