package com.learnspace.backend.repository;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.learnspace.backend.exception.ApiException;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Repository;

@Repository
@ConditionalOnProperty(name = "learnspace.legacy.directory")
public class LegacyReadStore {

    private static final Logger LOGGER = LoggerFactory.getLogger(LegacyReadStore.class);
    private final Path directory;
    private final ObjectMapper json;
    private final JdbcTemplate settingsDatabase;
    private final JdbcTemplate recordsDatabase;
    private final boolean postgresCourses;
    private final boolean postgresEnrollments;
    private final boolean postgresAttendance;
    private final boolean postgresCertificates;
    private final boolean postgresMonitoring;
    private final boolean postgresUsers;
    private final boolean postgresExtras;
    private final boolean postgresPracticeResults;
    private final boolean postgresForms;

    public LegacyReadStore(@Value("${learnspace.legacy.directory}") String directory, ObjectMapper json,
                           ObjectProvider<JdbcTemplate> jdbc,
                           @Value("${learnspace.settings.postgres:false}") boolean postgresSettings,
                           @Value("${learnspace.courses.postgres:false}") boolean postgresCourses,
                           @Value("${learnspace.enrollments.postgres:false}") boolean postgresEnrollments,
                           @Value("${learnspace.attendance.postgres:false}") boolean postgresAttendance,
                           @Value("${learnspace.certificates.postgres:false}") boolean postgresCertificates,
                           @Value("${learnspace.monitor.postgres:false}") boolean postgresMonitoring,
                           @Value("${learnspace.users.postgres:false}") boolean postgresUsers,
                           @Value("${learnspace.extras.postgres:false}") boolean postgresExtras,
                           @Value("${learnspace.practice-results.postgres:false}") boolean postgresPracticeResults,
                           @Value("${learnspace.forms.postgres:false}") boolean postgresForms) {
        if (directory.isBlank()) {
            throw new IllegalArgumentException("The configured legacy data directory must not be blank.");
        }
        this.directory = Path.of(directory).toAbsolutePath().normalize();
        if (!Files.isDirectory(this.directory) || !Files.isReadable(this.directory)) {
            throw new IllegalArgumentException("The configured legacy data directory must be readable.");
        }
        this.json = json;
        this.settingsDatabase = postgresSettings ? jdbc.getObject() : null;
        this.recordsDatabase = postgresCourses || postgresEnrollments || postgresAttendance || postgresCertificates
                || postgresMonitoring || postgresUsers || postgresExtras || postgresPracticeResults || postgresForms
                ? jdbc.getObject() : null;
        this.postgresCourses = postgresCourses;
        this.postgresEnrollments = postgresEnrollments;
        this.postgresAttendance = postgresAttendance;
        this.postgresCertificates = postgresCertificates;
        this.postgresMonitoring = postgresMonitoring;
        this.postgresUsers = postgresUsers;
        this.postgresExtras = postgresExtras;
        this.postgresPracticeResults = postgresPracticeResults;
        this.postgresForms = postgresForms;
    }

    public enum Dataset {
        COURSES("courses"), ENROLLMENTS("enrollments"), CERTIFICATES("certificates"),
        ASSIGNMENTS("assignments"), SUBMISSIONS("submissions"), NOTIFICATIONS("notifications"),
        QUIZZES("quizzes"), EXAM_RESULTS("exam_results"), ATTENDANCE("attendance"), EXAM_LOGS("exam_logs"),
        USERS("users"), ADMISSIONS("admissions"), CATEGORIES("categories"), FEEDBACK("feedback"),
        SETTINGS("settings");

        private final String filename;

        Dataset(String name) {
            this.filename = name + ".json";
        }
    }

    public List<JsonNode> read(Dataset dataset) {
        return read(dataset, false);
    }

    public List<JsonNode> readForUpdate(Dataset dataset) {
        return read(dataset, true);
    }

    public boolean usesPostgresUsers() {
        return postgresUsers;
    }

    public java.util.Optional<Boolean> toggleDatabaseUser(int id, String role) {
        try {
            return recordsDatabase.query("""
                    UPDATE users SET is_active = NOT COALESCE(is_active, true)
                    WHERE id = ? AND role = ? RETURNING is_active
                    """, (rows, row) -> rows.getBoolean(1), id, role).stream().findFirst();
        } catch (DataAccessException exception) {
            throw unavailable(Dataset.USERS);
        }
    }

    private List<JsonNode> read(Dataset dataset, boolean lock) {
        if (postgresForms && (dataset == Dataset.ADMISSIONS || dataset == Dataset.FEEDBACK)) {
            try {
                String sql = dataset == Dataset.ADMISSIONS
                        ? "SELECT COALESCE(jsonb_agg(jsonb_build_object('id', id)), '[]'::jsonb) FROM admissions"
                        : "SELECT COALESCE(jsonb_agg(jsonb_build_object('id', id, 'rating', rating)), '[]'::jsonb) FROM feedback";
                return records(json.readTree(recordsDatabase.queryForObject(sql, String.class)));
            } catch (IOException | DataAccessException exception) {
                throw unavailable(dataset);
            }
        }
        if (dataset == Dataset.USERS && postgresUsers) {
            try {
                return records(json.readTree(recordsDatabase.queryForObject("""
                        SELECT COALESCE(jsonb_agg(to_jsonb(account) ORDER BY id), '[]'::jsonb)
                        FROM (SELECT id, name, email, role, phone, dob, designation,
                                     is_active, qualifications, created_at FROM users) account
                        """, String.class)));
            } catch (IOException | DataAccessException exception) {
                throw unavailable(dataset);
            }
        }
        if (dataset == Dataset.EXAM_LOGS && postgresMonitoring) {
            try {
                return records(json.readTree(recordsDatabase.queryForObject("""
                        SELECT COALESCE(jsonb_agg(to_jsonb(log) ORDER BY timestamp DESC, id DESC), '[]'::jsonb)
                        FROM (SELECT id, user_id, student, event, details, image_url AS image, timestamp
                              FROM exam_logs ORDER BY timestamp DESC, id DESC LIMIT 100) log
                        """, String.class)));
            } catch (IOException | DataAccessException exception) {
                throw unavailable(dataset);
            }
        }
        String table = postgresTable(dataset);
        if (table != null) {
            try {
                if (dataset == Dataset.SUBMISSIONS && !lock) {
                    return records(json.readTree(recordsDatabase.queryForObject("""
                            WITH current_work AS (
                                SELECT w.assignment_id, w.student_id AS user_id, u.email AS user_email,
                                       w.grade AS score, w.submitted_at, w.graded_at
                                FROM assignment_work w JOIN users u ON u.id = w.student_id
                            ), combined AS (
                                SELECT to_jsonb(w) AS entry FROM current_work w
                                UNION ALL
                                SELECT old.entry FROM legacy_submissions s
                                CROSS JOIN LATERAL jsonb_array_elements(s.records) old(entry)
                                WHERE s.id = 1 AND NOT EXISTS (
                                    SELECT 1 FROM current_work w
                                    WHERE w.assignment_id::text = trim(old.entry->>'assignment_id')
                                      AND CASE WHEN nullif(trim(old.entry->>'user_email'), '') IS NOT NULL
                                               THEN lower(w.user_email) = lower(trim(old.entry->>'user_email'))
                                               ELSE w.user_id::text = trim(old.entry->>'user_id') END
                                )
                            )
                            SELECT COALESCE(jsonb_agg(entry), '[]'::jsonb) FROM combined
                            """, String.class)));
                }
                String sql = "SELECT records FROM " + table + " WHERE id = 1";
                if (lock) {
                    sql += " FOR UPDATE";
                }
                return records(json.readTree(recordsDatabase.queryForObject(sql, String.class)));
            } catch (IOException | DataAccessException exception) {
                throw unavailable(dataset);
            }
        }
        try (var stream = Files.newInputStream(directory.resolve(dataset.filename))) {
            JsonNode root = json.readTree(stream);
            return records(root);
        } catch (NoSuchFileException exception) {
            if (Files.isDirectory(directory)) {
                return List.of();
            }
            throw unavailable(dataset);
        } catch (IOException exception) {
            throw unavailable(dataset);
        }
    }

    private static List<JsonNode> records(JsonNode root) throws IOException {
        if (root == null || !root.isArray()) {
            throw new IOException("Expected a JSON array.");
        }
        List<JsonNode> records = new ArrayList<>();
        for (JsonNode record : root) {
            if (!record.isObject()) {
                throw new IOException("Expected a JSON object record.");
            }
            records.add(record);
        }
        return List.copyOf(records);
    }

    public ObjectNode readObject(Dataset dataset) {
        if (dataset == Dataset.SETTINGS && settingsDatabase != null) {
            try {
                return settingsDatabase.query("SELECT payload FROM platform_settings WHERE id = 1",
                        (rows, row) -> settingsObject(rows.getString(1)))
                        .stream().findFirst().orElseGet(json::createObjectNode);
            } catch (DataAccessException exception) {
                throw unavailable(dataset);
            }
        }
        try (var stream = Files.newInputStream(directory.resolve(dataset.filename))) {
            JsonNode root = json.readTree(stream);
            if (root != null && root.isObject()) {
                return (ObjectNode) root;
            }
            if (root != null && root.isArray() && root.isEmpty()) {
                return json.createObjectNode();
            }
            throw new IOException("Expected a JSON object.");
        } catch (NoSuchFileException exception) {
            if (Files.isDirectory(directory)) {
                return json.createObjectNode();
            }
            throw unavailable(dataset);
        } catch (IOException exception) {
            throw unavailable(dataset);
        }
    }

    public void writeEnrollments(List<JsonNode> enrollments) {
        write(Dataset.ENROLLMENTS, enrollments);
    }

    public void write(Dataset dataset, List<JsonNode> records) {
        String table = postgresTable(dataset);
        if (table != null) {
            try {
                if (recordsDatabase.update("UPDATE " + table + " SET records = CAST(? AS jsonb) WHERE id = 1",
                        json.valueToTree(records).toString()) != 1) {
                    throw unavailable(dataset);
                }
                return;
            } catch (DataAccessException exception) {
                throw unavailable(dataset);
            }
        }
        writeDocument(dataset, json.valueToTree(records));
    }

    public boolean usesPostgresPracticeResults() {
        return postgresPracticeResults;
    }

    private String postgresTable(Dataset dataset) {
        return switch (dataset) {
            case COURSES -> postgresCourses ? "legacy_courses" : null;
            case ENROLLMENTS -> postgresEnrollments ? "legacy_enrollments" : null;
            case ATTENDANCE -> postgresAttendance ? "legacy_attendance" : null;
            case CERTIFICATES -> postgresCertificates ? "legacy_certificates" : null;
            case ASSIGNMENTS -> postgresExtras ? "legacy_assignments" : null;
            case SUBMISSIONS -> postgresExtras ? "legacy_submissions" : null;
            case CATEGORIES -> postgresExtras ? "legacy_categories" : null;
            case NOTIFICATIONS -> postgresExtras ? "legacy_notifications" : null;
            case QUIZZES -> postgresExtras ? "legacy_quizzes" : null;
            case EXAM_RESULTS -> postgresPracticeResults ? "legacy_exam_results" : null;
            default -> null;
        };
    }

    public synchronized ObjectNode updateSettings(ObjectNode updates) {
        if (settingsDatabase != null) {
            try {
                return settingsDatabase.queryForObject("""
                        INSERT INTO platform_settings (id, payload) VALUES (1, CAST(? AS jsonb))
                        ON CONFLICT (id) DO UPDATE SET payload = platform_settings.payload || EXCLUDED.payload
                        RETURNING payload
                        """, (rows, row) -> settingsObject(rows.getString(1)), updates.toString());
            } catch (DataAccessException exception) {
                throw unavailable(Dataset.SETTINGS);
            }
        }
        ObjectNode result = readObject(Dataset.SETTINGS);
        result.setAll(updates);
        writeDocument(Dataset.SETTINGS, result);
        return result;
    }

    private ObjectNode settingsObject(String value) {
        try {
            if (json.readTree(value) instanceof ObjectNode object) {
                return object;
            }
        } catch (IOException exception) {
            throw unavailable(Dataset.SETTINGS);
        }
        throw unavailable(Dataset.SETTINGS);
    }

    private void writeDocument(Dataset dataset, JsonNode value) {
        Path target = directory.resolve(dataset.filename);
        Path temporary = null;
        try {
            if (!Files.isDirectory(directory) || !Files.isWritable(directory)) {
                throw new IOException("The configured legacy data directory is not writable.");
            }
            temporary = Files.createTempFile(directory, "." + dataset.filename + "-", ".tmp");
            byte[] content = json.writerWithDefaultPrettyPrinter().writeValueAsBytes(value);
            try (FileChannel channel = FileChannel.open(temporary,
                    StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING)) {
                ByteBuffer buffer = ByteBuffer.wrap(content);
                while (buffer.hasRemaining()) {
                    channel.write(buffer);
                }
                channel.force(true);
            }
            Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException exception) {
            LOGGER.error("Unable to persist legacy dataset {}", dataset.name(), exception);
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "Application data is temporarily unavailable.");
        } finally {
            if (temporary != null) {
                try {
                    Files.deleteIfExists(temporary);
                } catch (IOException exception) {
                    LOGGER.warn("Unable to remove a temporary legacy data file.");
                }
            }
        }
    }

    private ApiException unavailable(Dataset dataset) {
        LOGGER.warn("Unable to read legacy dataset {}", dataset.name());
        return new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "Application data is temporarily unavailable.");
    }
}
