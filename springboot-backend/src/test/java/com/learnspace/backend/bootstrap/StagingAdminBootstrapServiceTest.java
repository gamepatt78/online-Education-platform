package com.learnspace.backend.bootstrap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Map;
import java.util.OptionalInt;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

class StagingAdminBootstrapServiceTest {

    private static final String EMAIL =
            "ls-staging-rehearsal-01234567-89ab-cdef-0123-456789abcdef.admin@example.invalid";
    private static final String INSERT_SQL = "INSERT INTO learnspace_staging.users";

    private JdbcTemplate jdbc;
    private StagingAdminBootstrapService service;

    @BeforeEach
    void setUp() {
        jdbc = mock(JdbcTemplate.class);
        PlatformTransactionManager transactionManager = mock(PlatformTransactionManager.class);
        when(transactionManager.getTransaction(org.mockito.ArgumentMatchers.any()))
                .thenReturn(mock(TransactionStatus.class));
        service = new StagingAdminBootstrapService(jdbc, new TransactionTemplate(transactionManager));
        when(jdbc.queryForMap(anyString())).thenReturn(Map.of(
                "schema_name", "learnspace_staging",
                "role_name", "learnspace_staging_runtime"));
    }

    @Test
    void createsOneActiveAdminWithTheSharedBcryptEncoder() {
        String password = newTestPassword();
        when(jdbc.queryForObject(contains("WHERE role = 'admin'"), eq(Long.class))).thenReturn(0L, 1L);
        when(jdbc.queryForObject(contains("WHERE lower(email) = ?"), eq(Long.class), eq(EMAIL))).thenReturn(0L);
        when(jdbc.queryForObject(contains(INSERT_SQL), eq(Integer.class),
                eq("Staging Administrator"), eq(EMAIL), anyString())).thenReturn(42);
        when(jdbc.queryForObject(contains("WHERE id = ? AND lower(email) = ?"),
                eq(Integer.class), eq(42), eq(EMAIL))).thenReturn(1);

        assertThat(service.createAdministrator(EMAIL, password)).isEqualTo(OptionalInt.of(42));

        ArgumentCaptor<String> statement = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<String> hash = ArgumentCaptor.forClass(String.class);
        verify(jdbc).queryForObject(statement.capture(), eq(Integer.class),
                eq("Staging Administrator"), eq(EMAIL), hash.capture());
        assertThat(statement.getValue()).contains("'admin'", "TRUE", "'[]'::jsonb", "RETURNING id");
        assertThat(new BCryptPasswordEncoder(10).matches(password, hash.getValue())).isTrue();
        verify(jdbc).execute("SELECT pg_advisory_xact_lock(19539, 16708)");
    }

    @Test
    void refusesToCreateAnAdminOutsideTheStagingSchemaAndRuntimeRole() {
        when(jdbc.queryForMap(anyString())).thenReturn(Map.of(
                "schema_name", "public",
                "role_name", "learnspace_staging_runtime"));

        assertThatThrownBy(service::hasAdministrator)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Refusing initialization");

        verify(jdbc, never()).execute(anyString());
        verify(jdbc, never()).queryForObject(contains(INSERT_SQL), eq(Integer.class),
                anyString(), anyString(), anyString());
    }

    @Test
    void existingAdminMakesInitializationAnIdempotentNoOp() {
        String password = newTestPassword();
        when(jdbc.queryForObject(contains("WHERE role = 'admin'"), eq(Long.class))).thenReturn(1L);

        assertThat(service.createAdministrator(EMAIL, password)).isEmpty();

        verify(jdbc, never()).queryForObject(contains(INSERT_SQL), eq(Integer.class),
                anyString(), anyString(), anyString());
    }

    @Test
    void rejectsNonSyntheticEmailBeforeDatabaseAccess() {
        assertThatThrownBy(() -> service.createAdministrator("admin@example.com", newTestPassword()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("example.invalid");

        verify(jdbc, never()).queryForMap(anyString());
    }

    @Test
    void rejectsPasswordsThatExceedBcryptUtf8LimitBeforeDatabaseAccess() {
        String longUtf8Password = "é".repeat(37);

        assertThatThrownBy(() -> service.createAdministrator(EMAIL, longUtf8Password))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("72 UTF-8 bytes");

        verify(jdbc, never()).queryForMap(anyString());
    }

    private static String newTestPassword() {
        return UUID.randomUUID() + "Staging!";
    }
}
