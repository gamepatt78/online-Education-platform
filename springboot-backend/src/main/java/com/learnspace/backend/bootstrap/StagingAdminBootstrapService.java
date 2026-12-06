package com.learnspace.backend.bootstrap;

import com.learnspace.backend.security.AuthPasswordEncoder;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Locale;
import java.util.Map;
import java.util.OptionalInt;
import java.util.regex.Pattern;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

final class StagingAdminBootstrapService {

    private static final String TARGET_IDENTITY_SQL =
            "SELECT current_schema() AS schema_name, current_user AS role_name";
    private static final String ADMIN_COUNT_SQL =
            "SELECT count(*) FROM learnspace_staging.users WHERE role = 'admin'";
    private static final String EMAIL_COUNT_SQL =
            "SELECT count(*) FROM learnspace_staging.users WHERE lower(email) = ?";
    private static final String CREATED_ADMIN_COUNT_SQL = """
            SELECT count(*) FROM learnspace_staging.users
            WHERE id = ? AND lower(email) = ? AND role = 'admin' AND is_active IS TRUE
            """;
    private static final String ADMIN_LOCK_SQL = "SELECT pg_advisory_xact_lock(19539, 16708)";
    private static final String INSERT_ADMIN_SQL = """
            INSERT INTO learnspace_staging.users
                (name, email, password_hash, designation, role, is_active, qualifications)
            VALUES (?, ?, ?, 'Administrator', 'admin', TRUE, '[]'::jsonb)
            RETURNING id
            """;
    private static final Pattern SYNTHETIC_EMAIL =
            Pattern.compile("ls-staging-rehearsal-[a-f0-9-]{36}\\.admin@example\\.invalid");

    private final JdbcTemplate jdbc;
    private final TransactionTemplate transactions;

    StagingAdminBootstrapService(JdbcTemplate jdbc, TransactionTemplate transactions) {
        this.jdbc = jdbc;
        this.transactions = transactions;
    }

    boolean hasAdministrator() {
        verifyStagingConnection();
        return administratorCount() > 0;
    }

    OptionalInt createAdministrator(String email, CharSequence rawPassword) {
        String normalizedEmail = normalizeAndValidateEmail(email);
        validatePassword(rawPassword);
        String passwordHash = AuthPasswordEncoder.encode(rawPassword);

        Integer createdId = transactions.execute(status -> {
            verifyStagingConnection();
            jdbc.execute(ADMIN_LOCK_SQL);
            verifyStagingConnection();
            if (administratorCount() > 0) {
                return null;
            }
            Long matchingAccounts = jdbc.queryForObject(EMAIL_COUNT_SQL, Long.class, normalizedEmail);
            if (matchingAccounts == null || matchingAccounts != 0) {
                throw new IllegalStateException(
                        "The synthetic email already belongs to an account; no changes were made.");
            }
            Integer insertedId = jdbc.queryForObject(INSERT_ADMIN_SQL, Integer.class,
                    "Staging Administrator", normalizedEmail, passwordHash);
            if (insertedId == null || insertedId < 1) {
                throw new IllegalStateException("The staging administrator ID was not returned.");
            }
            Integer verifiedRows = jdbc.queryForObject(
                    CREATED_ADMIN_COUNT_SQL, Integer.class, insertedId, normalizedEmail);
            if (verifiedRows == null || verifiedRows != 1 || administratorCount() != 1) {
                throw new IllegalStateException(
                        "The staging administrator postcondition failed; the transaction will roll back.");
            }
            return insertedId;
        });
        return createdId == null ? OptionalInt.empty() : OptionalInt.of(createdId);
    }

    private void verifyStagingConnection() {
        Map<String, Object> identity = jdbc.queryForMap(TARGET_IDENTITY_SQL);
        if (!"learnspace_staging".equals(identity.get("schema_name"))
                || !"learnspace_staging_runtime".equals(identity.get("role_name"))) {
            throw new IllegalStateException(
                    "Refusing initialization: connect as learnspace_staging_runtime with learnspace_staging first in search_path.");
        }
    }

    private long administratorCount() {
        Long count = jdbc.queryForObject(ADMIN_COUNT_SQL, Long.class);
        if (count == null) {
            throw new IllegalStateException("Could not verify the staging administrator count.");
        }
        return count;
    }

    static String normalizeAndValidateEmail(String email) {
        if (email == null) {
            throw new IllegalArgumentException("A synthetic administrator email is required.");
        }
        String normalized = email.strip().toLowerCase(Locale.ROOT);
        if (normalized.length() > 255 || !SYNTHETIC_EMAIL.matcher(normalized).matches()) {
            throw new IllegalArgumentException(
                    "Use the run-specific address ls-staging-rehearsal-<UUID>.admin@example.invalid.");
        }
        return normalized;
    }

    static void validatePassword(CharSequence password) {
        if (password == null || password.length() < 16 || isBlank(password)) {
            throw new IllegalArgumentException("Password must contain at least 16 non-blank characters.");
        }
        ByteBuffer encoded = StandardCharsets.UTF_8.encode(CharBuffer.wrap(password));
        try {
            if (encoded.remaining() > 72) {
                throw new IllegalArgumentException("Password must be at most 72 UTF-8 bytes.");
            }
        } finally {
            if (encoded.hasArray()) {
                Arrays.fill(encoded.array(), (byte) 0);
            }
        }
    }

    private static boolean isBlank(CharSequence value) {
        for (int index = 0; index < value.length(); index++) {
            if (!Character.isWhitespace(value.charAt(index))) {
                return false;
            }
        }
        return true;
    }
}
