package com.learnspace.backend.service;

import static com.learnspace.backend.service.LegacyRecords.number;
import static com.learnspace.backend.repository.LegacyReadStore.Dataset.ADMISSIONS;
import static com.learnspace.backend.repository.LegacyReadStore.Dataset.ASSIGNMENTS;
import static com.learnspace.backend.repository.LegacyReadStore.Dataset.SUBMISSIONS;
import static com.learnspace.backend.repository.LegacyReadStore.Dataset.CATEGORIES;
import static com.learnspace.backend.repository.LegacyReadStore.Dataset.COURSES;
import static com.learnspace.backend.repository.LegacyReadStore.Dataset.ENROLLMENTS;
import static com.learnspace.backend.repository.LegacyReadStore.Dataset.EXAM_LOGS;
import static com.learnspace.backend.repository.LegacyReadStore.Dataset.FEEDBACK;
import static com.learnspace.backend.repository.LegacyReadStore.Dataset.NOTIFICATIONS;
import static com.learnspace.backend.repository.LegacyReadStore.Dataset.SETTINGS;
import static com.learnspace.backend.repository.LegacyReadStore.Dataset.USERS;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.learnspace.backend.dto.AdminDtos.MutationResponse;
import com.learnspace.backend.dto.AdminDtos.Result;
import com.learnspace.backend.dto.AdminDtos.StatusResponse;
import com.learnspace.backend.dto.AdminDtos.MessageResponse;
import com.learnspace.backend.entity.User;
import com.learnspace.backend.exception.ApiException;
import com.learnspace.backend.repository.LegacyReadStore;
import com.learnspace.backend.repository.UserRepository;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@ConditionalOnProperty(name = "learnspace.legacy.directory")
public class AdminService {

    private static final Pattern SUPPORT_EMAIL =
            Pattern.compile("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$");
    private static final ObjectNode DEFAULT_SETTINGS = defaultSettings();
    private static final List<String> PUBLIC_USER_FIELDS = List.of(
            "id", "name", "email", "phone", "dob", "designation", "role", "is_active", "created_at");

    private final LegacyReadStore store;
    private final UserRepository users;

    public AdminService(LegacyReadStore store, UserRepository users) {
        this.store = store;
        this.users = users;
    }

    public Result<ObjectNode> statistics() {
        List<JsonNode> users = store.read(USERS);
        List<JsonNode> students = users.stream().filter(user -> "student".equals(user.path("role").asText())).toList();
        List<JsonNode> teachers = users.stream().filter(user -> "teacher".equals(user.path("role").asText())).toList();
        List<JsonNode> courses = store.read(COURSES);
        List<JsonNode> enrollments = store.read(ENROLLMENTS);
        List<JsonNode> admissions = store.read(ADMISSIONS);
        List<JsonNode> submissions = store.read(SUBMISSIONS);
        List<JsonNode> logs = store.read(EXAM_LOGS);

        ObjectNode data = JsonNodeFactory.instance.objectNode();
        data.put("total_students", students.size());
        data.put("total_teachers", teachers.size());
        data.put("total_courses", courses.size());
        data.put("published_courses", countByStatus(courses, "published"));
        data.put("pending_courses", countByStatus(courses, "pending"));
        data.put("total_enrollments", enrollments.size());
        data.put("admissions_count", admissions.size());
        data.put("total_submissions", submissions.size());
        data.put("pending_evaluations", submissions.stream().filter(item ->
                !item.hasNonNull("score") && !item.hasNonNull("marks") && !item.hasNonNull("graded_at")).count());
        data.put("recent_logs_count", logs.size());
        data.set("recent_students", publicUsers(lastFiveReverse(students)));
        data.set("recent_courses", array(lastFiveReverse(courses)));
        return new Result<>(true, data);
    }

    public Result<ArrayNode> students() {
        List<JsonNode> students = store.read(USERS).stream()
                .filter(user -> "student".equals(user.path("role").asText())).toList();
        return new Result<>(true, publicUsers(students));
    }

    public Result<ArrayNode> teachers() {
        List<JsonNode> teachers = store.read(USERS).stream()
                .filter(user -> "teacher".equals(user.path("role").asText())).toList();
        return new Result<>(true, publicUsers(teachers));
    }

    @Transactional
    public StatusResponse toggleStudentStatus(JsonNode body) {
        return toggleStatus(body, "student", "Student");
    }

    @Transactional
    public StatusResponse toggleTeacherStatus(JsonNode body) {
        return toggleStatus(body, "teacher", "Teacher");
    }

    public Result<ArrayNode> courses() {
        return new Result<>(true, array(store.read(COURSES)));
    }

    @Transactional
    public MutationResponse<JsonNode> createCourse(JsonNode body) {
        JsonNode title = body == null ? null : body.get("title");
        JsonNode category = body == null ? null : body.get("category");
        if (!truthy(title) || !truthy(category)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Title and category are required.");
        }
        String titleText = jsString(title);
        List<JsonNode> courses = new ArrayList<>(store.readForUpdate(COURSES));
        ObjectNode course = JsonNodeFactory.instance.objectNode();
        course.put("id", nextId(courses));
        course.set("title", title);
        course.put("slug", titleText.toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z0-9]", "-"));
        course.set("category", category);
        setTruthyOr(course, "level", body.get("level"), "Beginner");
        setTruthyOr(course, "duration", body.get("duration"), "10 hours");
        setTruthyOr(course, "instructor", body.get("instructor"), "Admin Instructor");
        course.put("thumbnail", "/assets/images/thumb-1.png");
        course.put("status", "published");
        course.put("students_count", 0);
        setTruthyOr(course, "description", body.get("description"), "");
        courses.add(course);
        store.write(COURSES, courses);
        return new MutationResponse<>(true, "Course created successfully.", course);
    }

    @Transactional
    public MutationResponse<JsonNode> updateCourseStatus(String requestedId, JsonNode body) {
        Long id = parseId(requestedId);
        if (id == null) {
            throw new ApiException(HttpStatus.NOT_FOUND, "Course not found.");
        }
        List<JsonNode> courses = new ArrayList<>(store.readForUpdate(COURSES));
        JsonNode found = courses.stream().filter(course -> hasId(course, id)).findFirst()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Course not found."));
        if (!(found instanceof ObjectNode course)) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "Application data is temporarily unavailable.");
        }
        JsonNode status = body == null ? null : body.get("status");
        if (status == null) {
            course.remove("status");
        } else {
            course.set("status", status);
        }
        store.write(COURSES, courses);
        return new MutationResponse<>(true, "Course status updated to " + jsString(status) + ".", course);
    }

    @Transactional
    public MessageResponse deleteCourse(String requestedId) {
        Long id = parseId(requestedId);
        List<JsonNode> courses = new ArrayList<>(store.readForUpdate(COURSES));
        if (id != null) {
            courses.removeIf(course -> hasId(course, id));
        }
        store.write(COURSES, courses);
        return new MessageResponse(true, "Course deleted safely.");
    }

    public Result<ArrayNode> categories() {
        return new Result<>(true, array(store.read(CATEGORIES)));
    }

    @Transactional
    public MutationResponse<JsonNode> createCategory(JsonNode body) {
        JsonNode name = body == null ? null : body.get("name");
        if (!truthy(name)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Category name is required.");
        }
        List<JsonNode> categories = new ArrayList<>(store.readForUpdate(CATEGORIES));
        ObjectNode category = JsonNodeFactory.instance.objectNode();
        category.put("id", nextId(categories));
        category.set("name", name);
        category.put("slug", jsString(name).toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z0-9]", "-"));
        setTruthyOr(category, "icon", body.get("icon"), "fas fa-graduation-cap");
        setTruthyOr(category, "description", body.get("description"), "");
        categories.add(category);
        store.write(CATEGORIES, categories);
        return new MutationResponse<>(true, "Category added.", category);
    }

    @Transactional
    public MessageResponse deleteCategory(String requestedId) {
        Long id = parseId(requestedId);
        List<JsonNode> categories = new ArrayList<>(store.readForUpdate(CATEGORIES));
        if (id != null) {
            categories.removeIf(category -> hasId(category, id));
        }
        store.write(CATEGORIES, categories);
        return new MessageResponse(true, "Category removed.");
    }

    public Result<ArrayNode> enrollments() {
        return new Result<>(true, array(store.read(ENROLLMENTS)));
    }

    public Result<ArrayNode> assignments() {
        return new Result<>(true, array(store.read(ASSIGNMENTS)));
    }

    public Result<ObjectNode> reports() {
        List<JsonNode> users = store.read(USERS);
        List<JsonNode> courses = store.read(COURSES);
        List<JsonNode> enrollments = store.read(ENROLLMENTS);
        List<JsonNode> feedback = store.read(FEEDBACK);
        List<JsonNode> admissions = store.read(ADMISSIONS);
        ObjectNode data = JsonNodeFactory.instance.objectNode();
        data.put("total_users", users.size());
        data.put("student_count", users.stream().filter(item -> "student".equals(item.path("role").asText())).count());
        data.put("teacher_count", users.stream().filter(item -> "teacher".equals(item.path("role").asText())).count());
        data.put("courses_count", courses.size());
        data.put("enrollments_count", enrollments.size());
        data.put("feedback_count", feedback.size());
        data.put("admissions_count", admissions.size());
        if (feedback.isEmpty()) {
            data.put("average_feedback_rating", 0);
        } else {
            BigDecimal ratingTotal = feedback.stream()
                    .map(item -> number(item.path("rating")))
                    .filter(java.util.Objects::nonNull)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            data.put("average_feedback_rating",
                    ratingTotal.divide(BigDecimal.valueOf(feedback.size()), 1, java.math.RoundingMode.HALF_UP)
                            .toPlainString());
        }
        return new Result<>(true, data);
    }

    public Result<ArrayNode> notifications() {
        return new Result<>(true, array(store.read(NOTIFICATIONS)));
    }

    @Transactional
    public synchronized MutationResponse<JsonNode> createNotification(JsonNode body) {
        JsonNode title = body == null ? null : body.get("title");
        JsonNode message = body == null ? null : body.get("message");
        if (!truthy(title) || !truthy(message)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Title and message are required.");
        }
        List<JsonNode> notifications = new ArrayList<>(store.readForUpdate(NOTIFICATIONS));
        ObjectNode notification = JsonNodeFactory.instance.objectNode();
        notification.put("id", nextId(notifications));
        notification.set("title", title);
        notification.set("message", message);
        setTruthyOr(notification, "target", body.get("target"), "all");
        notification.put("timestamp", java.time.Instant.now().toString());
        notification.put("read", false);
        notifications.add(0, notification);
        store.write(NOTIFICATIONS, notifications);
        return new MutationResponse<>(true, "Notification broadcasted.", notification);
    }

    public Result<ObjectNode> settings() {
        ObjectNode settings = DEFAULT_SETTINGS.deepCopy();
        settings.setAll(store.readObject(SETTINGS));
        return new Result<>(true, settings);
    }

    public MutationResponse<ObjectNode> saveSettings(JsonNode body) {
        ObjectNode updates = JsonNodeFactory.instance.objectNode();
        JsonNode platformName = body != null && body.isObject() ? body.get("platform_name") : null;
        if (body != null && body.isObject() && body.has("platform_name")) {
            String value = platformName != null && platformName.isTextual() ? platformName.textValue().trim() : "";
            if (value.isEmpty() || value.length() > 120) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "Platform name must be 1 to 120 characters.");
            }
            updates.put("platform_name", value);
        }
        JsonNode supportEmail = body != null && body.isObject() ? body.get("support_email") : null;
        if (body != null && body.isObject() && body.has("support_email")) {
            String value = supportEmail != null && supportEmail.isTextual()
                    ? supportEmail.textValue().trim().toLowerCase(java.util.Locale.ROOT) : "";
            if (value.length() > 255 || !SUPPORT_EMAIL.matcher(value).matches()) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "A valid support email is required.");
            }
            updates.put("support_email", value);
        }
        JsonNode registrationOpen = body != null && body.isObject() ? body.get("registration_open") : null;
        if (body != null && body.isObject() && body.has("registration_open")) {
            if (registrationOpen == null || !registrationOpen.isBoolean()) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "Registration status must be a boolean.");
            }
            updates.set("registration_open", registrationOpen);
        }
        if (updates.isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Provide at least one supported setting.");
        }

        updates.put("updated_at", java.time.Instant.now().toString());
        ObjectNode settings = DEFAULT_SETTINGS.deepCopy();
        settings.setAll(store.updateSettings(updates));
        return new MutationResponse<>(true, "Settings saved successfully.", settings);
    }

    private StatusResponse toggleStatus(JsonNode body, String role, String displayRole) {
        Long requestedId = positiveInteger(body == null ? null : body.get("id"));
        if (requestedId == null || requestedId > Integer.MAX_VALUE) {
            throw notFound(displayRole);
        }
        if (store.usesPostgresUsers()) {
            boolean active = store.toggleDatabaseUser(requestedId.intValue(), role)
                    .orElseThrow(() -> notFound(displayRole));
            return new StatusResponse(true,
                    displayRole + " status set to " + (active ? "active" : "inactive") + ".", active);
        }
        List<JsonNode> records = new ArrayList<>(store.read(USERS));
        JsonNode matched = records.stream()
                .filter(user -> hasId(user, requestedId) && role.equals(user.path("role").asText()))
                .findFirst()
                .orElseThrow(() -> notFound(displayRole));
        if (!(matched instanceof ObjectNode updatedRecord)) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "Application data is temporarily unavailable.");
        }
        boolean active = matched.path("is_active").isBoolean() && !matched.path("is_active").booleanValue();

        users.findById(requestedId.intValue()).filter(user -> role.equals(user.getRole())).ifPresent(user -> {
            user.updateActiveStatus(active);
            users.save(user);
        });
        updatedRecord.put("is_active", active);
        store.write(USERS, records);
        return new StatusResponse(true,
                displayRole + " status set to " + (active ? "active" : "inactive") + ".", active);
    }

    private static ApiException notFound(String role) {
        return new ApiException(HttpStatus.NOT_FOUND, role + " not found.");
    }

    private static ObjectNode defaultSettings() {
        ObjectNode settings = JsonNodeFactory.instance.objectNode();
        settings.put("platform_name", "Online Education LMS");
        settings.put("support_email", "admin@edu.com");
        settings.put("registration_open", true);
        settings.put("default_role", "student");
        settings.put("theme_default", "light");
        return settings;
    }

    private static boolean truthy(JsonNode value) {
        if (value == null || value.isNull() || value.isMissingNode()) {
            return false;
        }
        if (value.isBoolean()) {
            return value.booleanValue();
        }
        if (value.isNumber()) {
            return value.decimalValue().compareTo(BigDecimal.ZERO) != 0;
        }
        return !value.isTextual() || !value.textValue().isEmpty();
    }

    private static void setTruthyOr(ObjectNode object, String field, JsonNode value, String fallback) {
        object.set(field, truthy(value) ? value : JsonNodeFactory.instance.textNode(fallback));
    }

    private static String jsString(JsonNode value) {
        if (value == null || value.isMissingNode()) {
            return "undefined";
        }
        if (value.isNull()) {
            return "null";
        }
        if (value.isTextual()) {
            return value.textValue();
        }
        return value.asText();
    }

    private static long nextId(List<JsonNode> records) {
        long max = 0;
        for (JsonNode record : records) {
            BigDecimal id = number(record.path("id"));
            if (id == null || id.stripTrailingZeros().scale() > 0) {
                throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE,
                        "Application data is temporarily unavailable.");
            }
            try {
                max = Math.max(max, id.longValueExact());
            } catch (ArithmeticException exception) {
                throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE,
                        "Application data is temporarily unavailable.");
            }
        }
        if (max >= 9_007_199_254_740_991L) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "Application data is temporarily unavailable.");
        }
        return max + 1;
    }

    private static Long parseId(String value) {
        if (value == null) {
            return null;
        }
        int end = 0;
        while (end < value.length() && Character.isDigit(value.charAt(end))) {
            end++;
        }
        if (end == 0) {
            return null;
        }
        try {
            return Long.parseLong(value.substring(0, end));
        } catch (NumberFormatException exception) {
            return null;
        }
    }

    private static long countByStatus(List<JsonNode> records, String status) {
        return records.stream().filter(record -> status.equals(record.path("status").asText())).count();
    }

    private static List<JsonNode> lastFiveReverse(List<JsonNode> records) {
        int first = Math.max(0, records.size() - 5);
        List<JsonNode> recent = new ArrayList<>(records.subList(first, records.size()));
        java.util.Collections.reverse(recent);
        return recent;
    }

    private static ArrayNode publicUsers(List<JsonNode> records) {
        ArrayNode result = JsonNodeFactory.instance.arrayNode();
        for (JsonNode user : records) {
            ObjectNode publicUser = JsonNodeFactory.instance.objectNode();
            for (String field : PUBLIC_USER_FIELDS) {
                if (user.has(field)) {
                    publicUser.set(field, user.get(field));
                }
            }
            JsonNode qualifications = user.path("qualifications");
            publicUser.set("qualifications", qualifications.isArray()
                    ? qualifications : JsonNodeFactory.instance.arrayNode());
            result.add(publicUser);
        }
        return result;
    }

    private static ArrayNode array(List<JsonNode> records) {
        ArrayNode result = JsonNodeFactory.instance.arrayNode();
        records.forEach(result::add);
        return result;
    }

    private static boolean hasId(JsonNode user, long id) {
        BigDecimal value = LegacyRecords.number(user.path("id"));
        return value != null && value.compareTo(BigDecimal.valueOf(id)) == 0;
    }

    private static Long positiveInteger(JsonNode value) {
        BigDecimal id = LegacyRecords.number(value);
        if (value != null && value.isBoolean()) {
            id = value.booleanValue() ? BigDecimal.ONE : BigDecimal.ZERO;
        }
        if (id == null || id.stripTrailingZeros().scale() > 0) {
            return null;
        }
        try {
            long result = id.longValueExact();
            return result > 0 && result <= 9_007_199_254_740_991L ? result : null;
        } catch (ArithmeticException exception) {
            return null;
        }
    }
}
