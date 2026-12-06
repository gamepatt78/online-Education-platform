package com.learnspace.backend.bootstrap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.URI;
import java.nio.CharBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.OptionalInt;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import javax.sql.DataSource;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.transaction.support.TransactionTemplate;

class StagingAdminBootstrapPostgresTest {

    private static final String RUN_MARKER =
            "ls-staging-rehearsal-01234567-89ab-cdef-0123-456789abcdef";
    private static final String EMAIL = RUN_MARKER + ".admin@example.invalid";
    private static final String OTHER_EMAIL =
            "ls-staging-rehearsal-aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa.admin@example.invalid";
    private static final String CREATE_POSTCONDITION_TRIGGER = """
            CREATE OR REPLACE FUNCTION learnspace_staging.invalidate_created_admin()
            RETURNS trigger
            LANGUAGE plpgsql
            SECURITY DEFINER
            SET search_path = learnspace_staging, pg_temp
            AS $function$
            BEGIN
                IF NEW.role = 'admin' THEN
                    UPDATE users SET is_active = FALSE WHERE id = NEW.id;
                END IF;
                RETURN NEW;
            END
            $function$
            """;

    @Test
    void verifiesInitializerSafetyAgainstDisposablePostgres() throws Exception {
        String baseUrl = System.getenv("LEARNSPACE_BOOTSTRAP_DISPOSABLE_PG_URL");
        Assumptions.assumeTrue(baseUrl != null && !baseUrl.isBlank(),
                "Set LEARNSPACE_BOOTSTRAP_DISPOSABLE_PG_URL to the disposable local PostgreSQL only.");
        verifyDisposableUrl(baseUrl);

        JdbcTemplate admin = jdbc(baseUrl, "postgres", "");
        prepareFixture(admin);

        JdbcTemplate runtime = jdbc(withCurrentSchema(baseUrl, "learnspace_staging"),
                "learnspace_staging_runtime", "");
        StagingAdminBootstrapService service = service(runtime);
        assertThat(service.hasAdministrator()).isFalse();

        StagingAdminBootstrapService wrongSchema = service(
                jdbc(withCurrentSchema(baseUrl, "public"), "learnspace_staging_runtime", ""));
        assertThatThrownBy(wrongSchema::hasAdministrator)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Refusing initialization");

        StagingAdminBootstrapService wrongRole = service(
                jdbc(withCurrentSchema(baseUrl, "learnspace_staging"), "postgres", ""));
        assertThatThrownBy(wrongRole::hasAdministrator)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Refusing initialization");

        verifyRollback(admin, service);
        verifySerializedDuplicatePrevention(admin, runtime, service);
    }

    private static void prepareFixture(JdbcTemplate admin) {
        admin.execute("CREATE ROLE learnspace_staging_runtime LOGIN");
        admin.execute("CREATE SCHEMA learnspace_staging");
        admin.execute("""
                CREATE TABLE learnspace_staging.users (
                    id SERIAL PRIMARY KEY,
                    name VARCHAR(100) NOT NULL,
                    email VARCHAR(255) NOT NULL UNIQUE,
                    password_hash VARCHAR(255) NOT NULL,
                    designation VARCHAR(100),
                    role VARCHAR(20) NOT NULL CHECK (role IN ('student', 'teacher', 'admin')),
                    is_active BOOLEAN NOT NULL DEFAULT TRUE,
                    qualifications JSONB NOT NULL
                )
                """);
        admin.execute("ALTER ROLE learnspace_staging_runtime SET search_path TO learnspace_staging, public");
        admin.execute("GRANT USAGE ON SCHEMA learnspace_staging TO learnspace_staging_runtime");
        admin.execute("GRANT SELECT, INSERT ON learnspace_staging.users TO learnspace_staging_runtime");
        admin.execute("GRANT USAGE, SELECT ON SEQUENCE learnspace_staging.users_id_seq "
                + "TO learnspace_staging_runtime");
    }

    private static void verifyRollback(JdbcTemplate admin, StagingAdminBootstrapService service) {
        admin.execute(CREATE_POSTCONDITION_TRIGGER);
        admin.execute("""
                CREATE TRIGGER invalidate_created_admin
                AFTER INSERT ON learnspace_staging.users
                FOR EACH ROW EXECUTE FUNCTION learnspace_staging.invalidate_created_admin()
                """);

        assertThatThrownBy(() -> service.createAdministrator(EMAIL, newTestPassword()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("postcondition failed");
        assertThat(admin.queryForObject("SELECT count(*) FROM learnspace_staging.users", Long.class)).isZero();

        admin.execute("DROP TRIGGER invalidate_created_admin ON learnspace_staging.users");
        admin.execute("DROP FUNCTION learnspace_staging.invalidate_created_admin()");
    }

    private static void verifySerializedDuplicatePrevention(
            JdbcTemplate admin, JdbcTemplate runtime, StagingAdminBootstrapService service) throws Exception {
        String firstPassword = newTestPassword();
        String secondPassword = newTestPassword();
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        var executor = Executors.newFixedThreadPool(2);
        try {
            var first = executor.submit(() -> createAfterBarrier(
                    service, firstPassword, ready, start));
            var second = executor.submit(() -> createAfterBarrier(
                    service, secondPassword, ready, start));
            assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
            start.countDown();

            List<OptionalInt> results = new ArrayList<>(List.of(
                    first.get(30, TimeUnit.SECONDS),
                    second.get(30, TimeUnit.SECONDS)));
            assertThat(results.stream().filter(OptionalInt::isPresent)).hasSize(1);
            assertThat(runtime.queryForObject(
                    "SELECT count(*) FROM learnspace_staging.users WHERE role = 'admin'", Long.class)).isEqualTo(1);

            Integer adminId = admin.queryForObject(
                    "SELECT id FROM learnspace_staging.users WHERE email = ?", Integer.class, EMAIL);
            String savedHash = admin.queryForObject(
                    "SELECT password_hash FROM learnspace_staging.users WHERE id = ?",
                    String.class, adminId);
            assertThat(new BCryptPasswordEncoder(10).matches(firstPassword, savedHash)
                    || new BCryptPasswordEncoder(10).matches(secondPassword, savedHash)).isTrue();
            assertThat(service.createAdministrator(OTHER_EMAIL, newTestPassword())).isEmpty();
            assertThat(runtime.queryForObject(
                    "SELECT count(*) FROM learnspace_staging.users WHERE role = 'admin'", Long.class)).isEqualTo(1);
        } finally {
            start.countDown();
            executor.shutdownNow();
        }
    }

    private static OptionalInt createAfterBarrier(
            StagingAdminBootstrapService service,
            String password,
            CountDownLatch ready,
            CountDownLatch start) throws InterruptedException {
        ready.countDown();
        if (!start.await(10, TimeUnit.SECONDS)) {
            throw new IllegalStateException("Concurrent initializer test did not start.");
        }
        return service.createAdministrator(EMAIL, CharBuffer.wrap(password));
    }

    private static StagingAdminBootstrapService service(JdbcTemplate jdbc) {
        DataSourceTransactionManager manager = new DataSourceTransactionManager(jdbc.getDataSource());
        return new StagingAdminBootstrapService(jdbc, new TransactionTemplate(manager));
    }

    private static JdbcTemplate jdbc(String url, String username, String password) {
        DriverManagerDataSource dataSource = new DriverManagerDataSource(url, username, password);
        return new JdbcTemplate(dataSource);
    }

    private static String withCurrentSchema(String url, String schema) {
        return url + (url.contains("?") ? "&" : "?") + "currentSchema=" + schema;
    }

    private static void verifyDisposableUrl(String url) {
        URI uri = URI.create(url.substring("jdbc:".length()));
        if (!"postgresql".equals(uri.getScheme())
                || !List.of("localhost", "127.0.0.1", "host.docker.internal").contains(uri.getHost())
                || uri.getPort() != 55439
                || !"/postgres".equals(uri.getPath())
                || uri.getUserInfo() != null) {
            throw new IllegalArgumentException(
                    "The initializer integration test only accepts the local disposable port 55439.");
        }
    }

    private static String newTestPassword() {
        return UUID.randomUUID() + "Local!";
    }
}
