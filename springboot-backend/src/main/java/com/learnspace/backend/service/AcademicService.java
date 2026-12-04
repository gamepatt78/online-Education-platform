package com.learnspace.backend.service;

import static com.learnspace.backend.repository.LegacyReadStore.Dataset.ADMISSIONS;
import static com.learnspace.backend.repository.LegacyReadStore.Dataset.EXAM_LOGS;
import static com.learnspace.backend.repository.LegacyReadStore.Dataset.FEEDBACK;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnspace.backend.dto.AcademicDtos.MessageResponse;
import com.learnspace.backend.dto.AcademicDtos.MonitorResult;
import com.learnspace.backend.exception.ApiException;
import com.learnspace.backend.repository.LegacyReadStore;
import com.learnspace.backend.security.AccountPrincipal;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

@Service
@ConditionalOnProperty(name = "learnspace.legacy.directory")
public class AcademicService {

    private static final Logger LOGGER = LoggerFactory.getLogger(AcademicService.class);
    private static final DateTimeFormatter LOG_TIMESTAMP = new DateTimeFormatterBuilder().appendInstant(3).toFormatter();
    private static final Pattern EMAIL = Pattern.compile("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$");
    private static final Pattern DATA_IMAGE = Pattern.compile(
            "^data:image/(png|jpeg);base64,([A-Za-z0-9+/]+={0,2})$", Pattern.CASE_INSENSITIVE);
    private static final byte[] PNG_SIGNATURE = new byte[] {
            (byte) 137, 80, 78, 71, 13, 10, 26, 10
    };

    private final LegacyReadStore store;
    private final ObjectMapper json;
    private final ObjectProvider<JdbcTemplate> jdbcProvider;
    private final Path imagesDirectory;
    private final boolean postgresMonitoring;
    private final boolean postgresForms;

    public record StoredImage(String contentType, byte[] bytes) {}
    private record MonitorImage(String extension, byte[] bytes) {}

    public AcademicService(
            LegacyReadStore store,
            ObjectMapper json,
            ObjectProvider<JdbcTemplate> jdbcProvider,
            @Value("${learnspace.monitor.images-dir:../design/monitor_events/images}") String imagesDirectory,
            @Value("${learnspace.monitor.postgres:false}") boolean postgresMonitoring,
            @Value("${learnspace.forms.postgres:false}") boolean postgresForms) {
        this.store = store;
        this.json = json;
        this.jdbcProvider = jdbcProvider;
        this.imagesDirectory = Path.of(imagesDirectory).toAbsolutePath().normalize();
        this.postgresMonitoring = postgresMonitoring;
        this.postgresForms = postgresForms;
    }

    public MessageResponse submitFeedback(AccountPrincipal student, JsonNode body) {
        String subject = text(body, "subject").trim();
        String feedback = text(body, "feedback").trim();
        Integer rating = numericInteger(body == null ? null : body.get("rating"));
        if (subject.isEmpty() || subject.length() > 120 || feedback.isEmpty() || feedback.length() > 2000
                || rating == null || rating < 1 || rating > 5) {
            throw new ApiException(HttpStatus.BAD_REQUEST,
                    "Enter a subject, a message of up to 2,000 characters, and a rating from 1 to 5.");
        }

        String feedbackText = subject + "\n" + feedback;
        JdbcTemplate jdbc = postgresForms ? jdbcProvider.getObject() : jdbcProvider.getIfAvailable();
        if (jdbc != null) {
            try {
                jdbc.update("INSERT INTO feedback (name, email, rating, feedback_text) VALUES (?, ?, ?, ?)",
                        student.name(), student.email(), rating, feedbackText);
                if (postgresForms) {
                    return new MessageResponse(true, "Feedback submitted successfully!");
                }
            } catch (DataAccessException exception) {
                if (postgresForms) {
                    throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "Feedback storage is temporarily unavailable.");
                }
                LOGGER.warn("PostgreSQL feedback persistence failed; storing the result in legacy JSON.", exception);
            }
        }
        List<JsonNode> records = new ArrayList<>(store.read(FEEDBACK));
        var saved = json.createObjectNode();
        saved.put("id", records.size() + 1);
        saved.put("name", student.name());
        saved.put("email", student.email());
        saved.put("rating", rating);
        saved.put("feedback_text", feedbackText);
        saved.put("created_at", Instant.now().toString());
        records.add(saved);
        store.write(FEEDBACK, records);
        return new MessageResponse(true, "Feedback submitted successfully!");
    }

    public MessageResponse submitAdmission(JsonNode body) {
        String fullName = text(body, "fullName").trim();
        String dobText = text(body, "dob").trim();
        String gender = text(body, "gender").trim().toLowerCase(java.util.Locale.ROOT);
        String previousDegree = text(body, "previousDegree").trim();
        String email = text(body, "email").trim().toLowerCase(java.util.Locale.ROOT);
        String phone = text(body, "phone").trim();
        String address = text(body, "address").trim();
        LocalDate dob = parseDate(dobText);
        if (fullName.isEmpty() || fullName.length() > 150 || dob == null
                || dob.isAfter(LocalDate.now(ZoneOffset.UTC))
                || !List.of("male", "female", "other").contains(gender)
                || previousDegree.isEmpty() || previousDegree.length() > 100
                || !EMAIL.matcher(email).matches() || email.length() > 255
                || phone.isEmpty() || phone.length() > 25 || address.isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST,
                    "Provide a valid name, date of birth, gender, previous degree, email, phone, and address.");
        }

        BigDecimal cgpa = parseOptionalDecimal(body == null ? null : body.get("cgpa"));
        if (cgpa == INVALID_DECIMAL || (cgpa != null && cgpa.abs().compareTo(new BigDecimal("99.99")) > 0)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "CGPA must fit the supported numeric range.");
        }
        Integer yearOfPassing = parseYear(body == null ? null : body.get("yearOfPassing"));
        if (yearOfPassing == INVALID_YEAR) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Year of passing must be a whole number.");
        }

        JdbcTemplate jdbc = postgresForms ? jdbcProvider.getObject() : jdbcProvider.getIfAvailable();
        if (jdbc != null) {
            try {
                jdbc.update("""
                        INSERT INTO admissions
                          (full_name, dob, gender, previous_degree, cgpa, year_of_passing, email, phone, address)
                        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                        """, fullName, dob, gender, previousDegree, cgpa, yearOfPassing, email, phone, address);
                if (postgresForms) {
                    return new MessageResponse(true, "Admission form submitted successfully!");
                }
            } catch (DataAccessException exception) {
                if (postgresForms) {
                    throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "Admission storage is temporarily unavailable.");
                }
                LOGGER.warn("PostgreSQL admission persistence failed; storing the result in legacy JSON.", exception);
            }
        }
        List<JsonNode> records = new ArrayList<>(store.read(ADMISSIONS));
        var saved = json.createObjectNode();
        saved.put("id", records.size() + 1);
        saved.put("fullName", fullName);
        saved.put("dob", dobText);
        saved.put("gender", gender);
        saved.put("previousDegree", previousDegree);
        if (cgpa == null) {
            saved.putNull("cgpa");
        } else {
            saved.put("cgpa", cgpa);
        }
        if (yearOfPassing == null) {
            saved.putNull("yearOfPassing");
        } else {
            saved.put("yearOfPassing", yearOfPassing);
        }
        saved.put("email", email);
        saved.put("phone", phone);
        saved.put("address", address);
        saved.put("created_at", Instant.now().toString());
        records.add(saved);
        store.write(ADMISSIONS, records);
        return new MessageResponse(true, "Admission form submitted successfully!");
    }

    public MonitorResult logMonitorEvent(AccountPrincipal student, JsonNode body) {
        String event = body != null && body.path("event").isTextual()
                ? body.path("event").textValue() : "activity";
        if (event.length() > 80) {
            event = event.substring(0, 80);
        }
        String details = body != null && body.path("details").isTextual()
                ? body.path("details").textValue() : "";
        if (details.length() > 500) {
            details = details.substring(0, 500);
        }
        MonitorImage image = decodeImage(body == null ? null : body.get("image"));
        if (postgresMonitoring) {
            String name = image == null ? null : java.util.UUID.randomUUID() + "." + image.extension();
            try {
                jdbcProvider.getObject().update("""
                        WITH event_row AS (
                            INSERT INTO exam_logs (user_id, student, event, details, image_url)
                            VALUES (?, ?, ?, ?, ?) RETURNING id
                        )
                        INSERT INTO monitoring_images (log_id, image_bytes)
                        SELECT id, CAST(? AS bytea) FROM event_row WHERE CAST(? AS boolean)
                        """, student.id(), student.email(), event, details, name == null ? "" : name,
                        image == null ? null : image.bytes(), image != null);
            } catch (DataAccessException exception) {
                throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "Monitoring storage is temporarily unavailable.");
            }
            return new MonitorResult("ok", "Event logged successfully", name);
        }
        String imageName = saveImage(event, image);
        JdbcTemplate jdbc = jdbcProvider.getIfAvailable();
        if (jdbc != null) {
            try {
                jdbc.update("INSERT INTO exam_logs (student, event, details, image_url) VALUES (?, ?, ?, ?)",
                        student.email(), event, details, imageName == null ? "" : imageName);
            } catch (DataAccessException exception) {
                LOGGER.warn("PostgreSQL exam log persistence failed; storing the result in legacy JSON.", exception);
            }
        }
        List<JsonNode> logs = new ArrayList<>(store.read(EXAM_LOGS));
        var saved = json.createObjectNode();
        saved.put("id", logs.size() + 1);
        saved.put("student", student.email());
        saved.put("event", event);
        saved.put("details", details);
        saved.put("image", imageName == null ? "" : imageName);
        saved.put("timestamp", Instant.now().toString());
        logs.add(0, saved);
        store.write(EXAM_LOGS, logs.subList(0, Math.min(100, logs.size())));
        return new MonitorResult("ok", "Event logged successfully", imageName);
    }

    public JsonNode examLogs() {
        JdbcTemplate jdbc = jdbcProvider.getIfAvailable();
        if (jdbc != null) {
            try {
                List<Map<String, Object>> rows =
                        jdbc.queryForList("SELECT id, user_id, student, event, details, image_url, timestamp FROM exam_logs ORDER BY timestamp DESC LIMIT ?", 50);
                for (Map<String, Object> row : rows) {
                    if (row.get("timestamp") instanceof Timestamp timestamp) {
                        row.put("timestamp", LOG_TIMESTAMP.format(timestamp.toInstant()));
                    }
                }
                return json.valueToTree(rows);
            } catch (DataAccessException exception) {
                if (postgresMonitoring) {
                    throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "Monitoring storage is temporarily unavailable.");
                }
                LOGGER.warn("PostgreSQL exam log retrieval failed; reading legacy JSON.", exception);
            }
        }
        List<JsonNode> logs = store.read(EXAM_LOGS);
        return json.valueToTree(logs.subList(0, Math.min(50, logs.size())));
    }

    public StoredImage monitorImage(String name) {
        if (!postgresMonitoring || !name.matches("[a-f0-9-]{36}\\.(png|jpg)")) {
            throw new ApiException(HttpStatus.NOT_FOUND, "Monitoring image not found.");
        }
        try {
            return jdbcProvider.getObject().query("""
                    SELECT images.image_bytes FROM monitoring_images images
                    JOIN exam_logs logs ON logs.id = images.log_id
                    WHERE logs.image_url = ?
                    """, (rows, row) -> new StoredImage(name.endsWith(".png") ? "image/png" : "image/jpeg",
                            rows.getBytes(1)), name).stream().findFirst()
                    .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Monitoring image not found."));
        } catch (DataAccessException exception) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "Monitoring storage is temporarily unavailable.");
        }
    }

    private static MonitorImage decodeImage(JsonNode image) {
        if (image == null || !image.isTextual() || image.textValue().length() > 1_500_000) {
            return null;
        }
        Matcher matcher = DATA_IMAGE.matcher(image.textValue());
        if (!matcher.matches()) {
            return null;
        }
        String extension = matcher.group(1).equalsIgnoreCase("png") ? "png" : "jpg";
        byte[] content;
        try {
            content = Base64.getDecoder().decode(matcher.group(2));
        } catch (IllegalArgumentException exception) {
            LOGGER.warn("Invalid base64 monitor image was ignored.");
            return null;
        }
        if (content.length > 1_000_000 || !hasImageSignature(content, extension)) {
            return null;
        }
        return new MonitorImage(extension, content);
    }

    private String saveImage(String event, MonitorImage image) {
        if (image == null) return null;
        String imageName = event.replaceAll("[^a-zA-Z0-9]", "_") + "_" + Instant.now().toEpochMilli()
                + "." + image.extension();
        Path target = imagesDirectory.resolve(imageName).normalize();
        if (!target.getParent().equals(imagesDirectory)) {
            return null;
        }
        try {
            Files.createDirectories(imagesDirectory);
            Files.write(target, image.bytes());
            return imageName;
        } catch (IOException exception) {
            LOGGER.warn("Unable to persist monitor image.", exception);
            return null;
        }
    }

    private static boolean hasImageSignature(byte[] content, String extension) {
        if ("png".equals(extension)) {
            if (content.length < PNG_SIGNATURE.length) {
                return false;
            }
            for (int index = 0; index < PNG_SIGNATURE.length; index++) {
                if (content[index] != PNG_SIGNATURE[index]) {
                    return false;
                }
            }
            return true;
        }
        return content.length >= 3 && content[0] == (byte) 0xff
                && content[1] == (byte) 0xd8 && content[2] == (byte) 0xff;
    }

    private static BigDecimal parseOptionalDecimal(JsonNode value) {
        if (value == null || value.isNull() || (value.isTextual() && value.textValue().isEmpty())) {
            return null;
        }
        BigDecimal decimal = numeric(value);
        return decimal == null ? INVALID_DECIMAL : decimal;
    }

    private static Integer parseYear(JsonNode value) {
        if (value == null || value.isNull() || (value.isTextual() && value.textValue().trim().isEmpty())) {
            return null;
        }
        String input = value.isTextual() ? value.textValue().trim() : value.asText();
        if (value.isTextual() && input.matches("\\d{4}-(0[1-9]|1[0-2])")) {
            input = input.substring(0, 4);
        }
        BigDecimal decimal = numeric(value.isTextual()
                ? com.fasterxml.jackson.databind.node.JsonNodeFactory.instance.textNode(input) : value);
        if (decimal == null || decimal.stripTrailingZeros().scale() > 0) {
            return INVALID_YEAR;
        }
        try {
            return decimal.intValueExact();
        } catch (ArithmeticException exception) {
            return INVALID_YEAR;
        }
    }

    private static final BigDecimal INVALID_DECIMAL = new BigDecimal("1000");
    private static final Integer INVALID_YEAR = Integer.MIN_VALUE;

    private static BigDecimal numeric(JsonNode value) {
        if (value == null || value.isNull() || value.isMissingNode()) {
            return null;
        }
        if (value.isNumber()) {
            return value.decimalValue();
        }
        if (value.isTextual() && !value.textValue().isBlank()) {
            try {
                return new BigDecimal(value.textValue().trim());
            } catch (NumberFormatException exception) {
                return null;
            }
        }
        if (value.isBoolean()) {
            return value.booleanValue() ? BigDecimal.ONE : BigDecimal.ZERO;
        }
        return null;
    }

    private static Integer numericInteger(JsonNode value) {
        BigDecimal number = numeric(value);
        if (number == null || number.stripTrailingZeros().scale() > 0) {
            return null;
        }
        try {
            return number.intValueExact();
        } catch (ArithmeticException exception) {
            return null;
        }
    }

    private static String text(JsonNode body, String field) {
        JsonNode value = body == null ? null : body.get(field);
        return value != null && value.isTextual() ? value.textValue() : "";
    }

    private static LocalDate parseDate(String value) {
        if (value == null || !value.matches("\\d{4}-\\d{2}-\\d{2}")) {
            return null;
        }
        try {
            return LocalDate.parse(value);
        } catch (DateTimeParseException exception) {
            return null;
        }
    }
}
