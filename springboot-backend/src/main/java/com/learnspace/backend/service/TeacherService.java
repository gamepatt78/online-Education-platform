package com.learnspace.backend.service;

import static com.learnspace.backend.repository.LegacyReadStore.Dataset.ASSIGNMENTS;
import static com.learnspace.backend.repository.LegacyReadStore.Dataset.ATTENDANCE;
import static com.learnspace.backend.repository.LegacyReadStore.Dataset.COURSES;
import static com.learnspace.backend.repository.LegacyReadStore.Dataset.ENROLLMENTS;
import static com.learnspace.backend.repository.LegacyReadStore.Dataset.EXAM_LOGS;
import static com.learnspace.backend.repository.LegacyReadStore.Dataset.SUBMISSIONS;
import static com.learnspace.backend.repository.LegacyReadStore.Dataset.USERS;
import static com.learnspace.backend.service.LegacyRecords.number;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.learnspace.backend.dto.TeacherDtos.MutationResponse;
import com.learnspace.backend.dto.TeacherDtos.Result;
import com.learnspace.backend.exception.ApiException;
import com.learnspace.backend.repository.LegacyReadStore;
import com.learnspace.backend.security.AccountPrincipal;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@ConditionalOnProperty(name = "learnspace.legacy.directory")
public class TeacherService {

    private final LegacyReadStore store;

    public TeacherService(LegacyReadStore store) {
        this.store = store;
    }

    public Result<ObjectNode> dashboard(AccountPrincipal teacher) {
        List<JsonNode> courses = ownedCourses(teacher);
        Set<BigDecimal> courseIds = courseIds(courses);
        List<JsonNode> assignments = ownedAssignments(teacher, courseIds);
        Set<BigDecimal> assignmentIds = ids(assignments, "id");
        long enrollmentCount = store.read(ENROLLMENTS).stream()
                .filter(item -> includes(courseIds, item.path("course_id"))).count();
        var submissions = store.read(SUBMISSIONS).stream()
                .filter(item -> includes(assignmentIds, item.path("assignment_id"))
                        || isOwnedByTeacher(item, teacher)).toList();
        long logCount = store.read(EXAM_LOGS).stream()
                .filter(item -> includes(courseIds, item.path("course_id"))
                        || isOwnedByTeacher(item, teacher)).count();
        long published = courses.stream().filter(item -> "published".equals(item.path("status").asText())).count();
        long pending = courses.stream().filter(item -> "pending".equals(item.path("status").asText())).count();

        ObjectNode data = JsonNodeFactory.instance.objectNode();
        data.put("total_courses", courses.size());
        data.put("published_courses", published);
        data.put("pending_courses", pending);
        data.put("enrolled_students", enrollmentCount);
        data.put("submissions_received", submissions.size());
        data.put("pending_evaluations", submissions.stream().filter(item ->
                !item.hasNonNull("score") && !item.hasNonNull("marks") && !item.hasNonNull("graded_at")).count());
        data.put("active_exams_monitored", logCount);
        return new Result<>(true, data);
    }

    public Result<List<JsonNode>> courses(AccountPrincipal teacher) {
        return new Result<>(true, ownedCourses(teacher));
    }

    @Transactional
    public synchronized MutationResponse<JsonNode> createCourse(AccountPrincipal teacher, JsonNode body) {
        JsonNode titleNode = body == null ? null : body.get("title");
        String title = titleNode != null && titleNode.isTextual() ? titleNode.textValue().trim() : null;
        if (title == null || title.isEmpty() || title.length() > 120) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "A title of 1 to 120 characters is required.");
        }

        List<JsonNode> courses = new ArrayList<>(store.readForUpdate(COURSES));
        ObjectNode course = JsonNodeFactory.instance.objectNode();
        course.put("id", nextId(courses, "id"));
        course.put("title", title);
        course.put("slug", title.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "-"));
        course.put("category", trimmedOr(body.get("category"), "Development"));
        course.set("level", truthy(body.get("level")) ? body.get("level") : JsonNodeFactory.instance.textNode("Beginner"));
        course.set("duration", truthy(body.get("duration")) ? body.get("duration") : JsonNodeFactory.instance.textNode("15 hours"));
        course.put("instructor", hasText(teacher.name()) ? teacher.name() : teacher.email());
        course.put("teacher_id", teacher.id());
        course.put("teacher_email", teacher.email().toLowerCase(Locale.ROOT));
        course.put("thumbnail", "/assets/images/thumb-1.png");
        course.put("status", "pending");
        course.put("students_count", 0);
        JsonNode description = body.get("description");
        course.set("description", truthy(description) ? description : JsonNodeFactory.instance.textNode(""));
        courses.add(course);
        store.write(COURSES, courses);
        return new MutationResponse<>(true, "Course created and submitted for Admin approval!", course);
    }

    public Result<List<JsonNode>> assignments(AccountPrincipal teacher) {
        return new Result<>(true, ownedAssignments(teacher, courseIds(ownedCourses(teacher))));
    }

    @Transactional
    public synchronized MutationResponse<JsonNode> createAssignment(AccountPrincipal teacher, JsonNode body) {
        JsonNode titleNode = body == null ? null : body.get("title");
        String title = titleNode != null && titleNode.isTextual() ? titleNode.textValue().trim() : null;
        if (title == null || title.isEmpty() || title.length() > 120) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "A title of 1 to 120 characters is required.");
        }
        Long courseId = positiveInteger(body == null ? null : body.get("course_id"));
        if (courseId == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "A course you own is required.");
        }
        JsonNode course = ownedCourses(teacher).stream()
                .filter(item -> hasId(item, "id", courseId))
                .findFirst()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Course not found."));

        JsonNode deadlineNode = body.get("deadline");
        String deadline = deadlineNode != null && deadlineNode.isTextual() ? deadlineNode.textValue() : "";
        JsonNode descriptionNode = body.get("description");
        if ((truthy(deadlineNode) && !validDate(deadline))
                || (descriptionNode != null
                && (!descriptionNode.isTextual() || descriptionNode.textValue().trim().length() > 2000))) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Check the assignment deadline and description.");
        }
        Long marks = positiveInteger(body.get("total_marks"));
        if (marks == null || marks > 10_000) {
            throw new ApiException(HttpStatus.BAD_REQUEST,
                    "Total marks must be a whole number from 1 to 10,000.");
        }

        List<JsonNode> assignments = new ArrayList<>(store.readForUpdate(ASSIGNMENTS));
        ObjectNode assignment = JsonNodeFactory.instance.objectNode();
        assignment.put("id", nextId(assignments, "id"));
        assignment.put("course_id", courseId);
        if (course.has("title")) {
            assignment.set("course_title", course.get("title"));
        }
        assignment.put("title", title);
        assignment.put("deadline", deadline);
        assignment.put("description", descriptionNode != null && descriptionNode.isTextual()
                ? descriptionNode.textValue().trim() : "");
        assignment.put("total_marks", marks);
        assignment.put("teacher_id", teacher.id());
        assignment.put("teacher_email", teacher.email().toLowerCase(Locale.ROOT));
        assignment.put("submissions_count", 0);
        assignment.put("status", "open");
        assignment.put("created_at", Instant.now().toString());
        assignments.add(assignment);
        store.write(ASSIGNMENTS, assignments);
        return new MutationResponse<>(true, "Assignment published for enrolled students.", assignment);
    }

    public Result<List<JsonNode>> students(AccountPrincipal teacher) {
        Set<BigDecimal> courseIds = courseIds(ownedCourses(teacher));
        List<JsonNode> enrollments = store.read(ENROLLMENTS).stream()
                .filter(item -> includes(courseIds, item.path("course_id"))).toList();
        return new Result<>(true, enrollments);
    }

    public Result<ObjectNode> attendance(AccountPrincipal teacher, String requestedCourseId, String date) {
        Long courseId = positiveInteger(requestedCourseId);
        if (courseId == null || !validDate(date)) {
            throw new ApiException(HttpStatus.BAD_REQUEST,
                    "A valid course and attendance date are required.");
        }
        JsonNode course = findOwnedCourse(teacher, courseId);
        List<StudentRecord> students = courseStudents(courseId);
        JsonNode saved = store.read(ATTENDANCE).stream()
                .filter(item -> hasId(item, "course_id", courseId))
                .filter(item -> date.equals(item.path("date").asText()))
                .filter(item -> isOwnedByTeacher(item, teacher))
                .findFirst().orElse(null);
        Map<String, JsonNode> byEmail = new LinkedHashMap<>();
        Map<Long, JsonNode> byId = new LinkedHashMap<>();
        JsonNode savedRecords = saved == null ? null : saved.path("records");
        if (savedRecords != null && savedRecords.isArray()) {
            for (JsonNode record : savedRecords) {
                String email = record.path("user_email").asText("").toLowerCase(Locale.ROOT);
                Long id = positiveInteger(record.get("student_id"));
                if (!email.isEmpty()) {
                    byEmail.put(email, record);
                }
                if (id != null && email.isEmpty()) {
                    byId.put(id, record);
                }
            }
        }
        ArrayNode records = JsonNodeFactory.instance.arrayNode();
        for (StudentRecord student : students) {
            JsonNode previous = byEmail.get(student.email());
            if (previous == null && student.id() != null) {
                previous = byId.get(student.id());
            }
            ObjectNode record = JsonNodeFactory.instance.objectNode();
            if (student.id() == null) {
                record.putNull("student_id");
            } else {
                record.put("student_id", student.id());
            }
            record.put("user_email", student.email());
            record.put("name", student.name());
            record.put("status", previous == null ? "" : previous.path("status").asText(""));
            record.put("remarks", previous == null ? "" : previous.path("remarks").asText(""));
            records.add(record);
        }
        ObjectNode data = JsonNodeFactory.instance.objectNode();
        data.put("course_id", courseId);
        data.set("course_title", course.get("title"));
        data.put("date", date);
        data.set("records", records);
        return new Result<>(true, data);
    }

    @Transactional
    public synchronized MutationResponse<JsonNode> saveAttendance(AccountPrincipal teacher, JsonNode body) {
        Long courseId = positiveInteger(body == null ? null : body.get("course_id"));
        String date = body == null || body.get("date") == null || !body.get("date").isTextual()
                ? null : body.get("date").textValue();
        JsonNode requestRecords = body == null ? null : body.get("records");
        if (courseId == null || !validDate(date) || requestRecords == null || !requestRecords.isArray()) {
            throw new ApiException(HttpStatus.BAD_REQUEST,
                    "Provide a valid course, date, and attendance record list.");
        }
        JsonNode course = findOwnedCourse(teacher, courseId);
        List<StudentRecord> students = courseStudents(courseId);
        if (students.isEmpty() || requestRecords.size() != students.size()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Attendance must include every enrolled student.");
        }

        List<ObjectNode> normalized = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (JsonNode requested : requestRecords) {
            String email = requested.path("user_email").asText("").trim().toLowerCase(Locale.ROOT);
            Long requestedId = positiveInteger(requested.get("student_id"));
            StudentRecord student = students.stream()
                    .filter(item -> email.isEmpty() ? requestedId != null && requestedId.equals(item.id())
                            : email.equals(item.email()))
                    .findFirst().orElse(null);
            String status = requested.path("status").asText("");
            JsonNode remarksNode = requested.get("remarks");
            if (student == null || !Set.of("present", "absent", "late").contains(status)
                    || remarksNode == null || !remarksNode.isTextual()
                    || remarksNode.textValue().length() > 300) {
                throw new ApiException(HttpStatus.BAD_REQUEST,
                        "Attendance contains an invalid student, status, or remark.");
            }
            String key = student.id() == null ? "email:" + student.email() : "id:" + student.id();
            if (!seen.add(key)) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "Each enrolled student must appear once.");
            }
            ObjectNode record = JsonNodeFactory.instance.objectNode();
            if (student.id() == null) {
                record.putNull("student_id");
            } else {
                record.put("student_id", student.id());
            }
            record.put("user_email", student.email());
            record.put("name", student.name());
            record.put("status", status);
            record.put("remarks", remarksNode.textValue().trim());
            normalized.add(record);
        }
        if (seen.size() != students.size()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Attendance must include every enrolled student.");
        }

        List<JsonNode> entries = new ArrayList<>(store.readForUpdate(ATTENDANCE));
        int existingIndex = -1;
        for (int index = 0; index < entries.size(); index++) {
            JsonNode item = entries.get(index);
            if (hasId(item, "course_id", courseId) && date.equals(item.path("date").asText())
                    && isOwnedByTeacher(item, teacher)) {
                existingIndex = index;
                break;
            }
        }
        ObjectNode entry = JsonNodeFactory.instance.objectNode();
        Long existingId = existingIndex < 0 ? null : positiveInteger(entries.get(existingIndex).get("id"));
        entry.put("id", existingId == null ? Instant.now().toEpochMilli() : existingId);
        entry.put("teacher_id", teacher.id());
        entry.put("teacher_email", teacher.email().toLowerCase(Locale.ROOT));
        entry.put("course_id", courseId);
        entry.set("course_title", course.get("title"));
        entry.put("date", date);
        ArrayNode normalizedArray = JsonNodeFactory.instance.arrayNode();
        normalized.forEach(normalizedArray::add);
        entry.set("records", normalizedArray);
        entry.put("updated_at", Instant.now().toString());
        if (existingIndex < 0) {
            entries.add(entry);
        } else {
            entries.set(existingIndex, entry);
        }
        store.write(ATTENDANCE, entries);
        return new MutationResponse<>(true, "Attendance saved successfully.", entry);
    }

    public Result<ObjectNode> reports(AccountPrincipal teacher, String startDate, String endDate) {
        if ((startDate != null && !startDate.isEmpty() && !validDate(startDate))
                || (endDate != null && !endDate.isEmpty() && !validDate(endDate))
                || (startDate != null && !startDate.isEmpty() && endDate != null && !endDate.isEmpty()
                && startDate.compareTo(endDate) > 0)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Report date range is invalid.");
        }
        List<JsonNode> courses = ownedCourses(teacher);
        Set<BigDecimal> courseIds = courseIds(courses);
        Map<BigDecimal, String> courseTitleById = new LinkedHashMap<>();
        for (JsonNode course : courses) {
            BigDecimal id = number(course.path("id"));
            if (id != null) {
                courseTitleById.put(id, course.path("title").asText("Course"));
            }
        }
        List<ReportAttendance> attendance = new ArrayList<>();
        for (JsonNode entry : store.read(ATTENDANCE)) {
            BigDecimal courseId = number(entry.path("course_id"));
            String entryDate = entry.path("date").asText("");
            if (!courseIds.contains(courseId) || !isOwnedByTeacher(entry, teacher)
                    || (startDate != null && !startDate.isEmpty() && entryDate.compareTo(startDate) < 0)
                    || (endDate != null && !endDate.isEmpty() && entryDate.compareTo(endDate) > 0)
                    || !entry.path("records").isArray()) {
                continue;
            }
            for (JsonNode record : entry.path("records")) {
                attendance.add(new ReportAttendance(entryDate, courseId,
                        courseTitleById.getOrDefault(courseId, "Course"), record.path("status").asText("")));
            }
        }

        Map<BigDecimal, List<JsonNode>> enrollmentsByCourse = new LinkedHashMap<>();
        for (JsonNode enrollment : store.read(ENROLLMENTS)) {
            BigDecimal courseId = number(enrollment.path("course_id"));
            if (courseIds.contains(courseId)) {
                enrollmentsByCourse.computeIfAbsent(courseId, ignored -> new ArrayList<>()).add(enrollment);
            }
        }
        List<JsonNode> assignments = ownedAssignments(teacher, courseIds);
        Set<BigDecimal> assignmentIds = ids(assignments, "id");
        List<JsonNode> submissions = store.read(SUBMISSIONS).stream()
                .filter(item -> includes(assignmentIds, item.path("assignment_id"))).toList();

        Map<String, Totals> byDate = new LinkedHashMap<>();
        Map<BigDecimal, Totals> byCourse = new LinkedHashMap<>();
        long presentCount = 0;
        for (ReportAttendance record : attendance) {
            boolean present = "present".equals(record.status()) || "late".equals(record.status());
            Totals dateTotals = byDate.computeIfAbsent(record.date(), ignored -> new Totals());
            dateTotals.total++;
            if (present) {
                dateTotals.present++;
                presentCount++;
            }
            Totals courseTotals = byCourse.computeIfAbsent(record.courseId(), ignored ->
                    new Totals(courseTitleById.getOrDefault(record.courseId(), "Course")));
            courseTotals.total++;
            if (present) {
                courseTotals.present++;
            }
        }
        long expectedSubmissions = 0;
        for (JsonNode assignment : assignments) {
            BigDecimal courseId = number(assignment.path("course_id"));
            expectedSubmissions += enrollmentsByCourse.getOrDefault(courseId, List.of()).size();
        }
        List<BigDecimal> scores = submissions.stream()
                .map(item -> item.hasNonNull("score") ? number(item.get("score")) : number(item.get("marks")))
                .filter(value -> value != null).toList();

        ObjectNode data = JsonNodeFactory.instance.objectNode();
        data.put("total_attendance_records", attendance.size());
        data.set("attendance_rate", attendance.isEmpty() ? JsonNodeFactory.instance.nullNode()
                : JsonNodeFactory.instance.numberNode(roundPercent(presentCount, attendance.size())));
        data.put("assignment_count", assignments.size());
        data.set("assignment_completion_rate", expectedSubmissions == 0
                ? JsonNodeFactory.instance.nullNode()
                : JsonNodeFactory.instance.numberNode(roundPercent(submissions.size(), expectedSubmissions)));
        data.set("average_score", scores.isEmpty() ? JsonNodeFactory.instance.nullNode()
                : JsonNodeFactory.instance.numberNode(averageScore(scores)));

        ArrayNode dateRows = JsonNodeFactory.instance.arrayNode();
        byDate.entrySet().stream().sorted(Map.Entry.comparingByKey()).forEach(entry -> {
            ObjectNode row = JsonNodeFactory.instance.objectNode();
            row.put("date", entry.getKey());
            row.put("rate", roundPercent(entry.getValue().present, entry.getValue().total));
            dateRows.add(row);
        });
        data.set("attendance_by_date", dateRows);

        ArrayNode courseRows = JsonNodeFactory.instance.arrayNode();
        byCourse.values().forEach(totals -> {
            ObjectNode row = JsonNodeFactory.instance.objectNode();
            row.put("course_title", totals.title);
            row.put("rate", roundPercent(totals.present, totals.total));
            courseRows.add(row);
        });
        data.set("attendance_by_course", courseRows);

        ArrayNode performance = JsonNodeFactory.instance.arrayNode();
        for (JsonNode assignment : assignments) {
            BigDecimal assignmentId = number(assignment.path("id"));
            BigDecimal courseId = number(assignment.path("course_id"));
            long submissionCount = submissions.stream()
                    .filter(item -> assignmentId != null && assignmentId.equals(number(item.path("assignment_id"))))
                    .count();
            ObjectNode row = JsonNodeFactory.instance.objectNode();
            row.set("title", assignment.get("title"));
            row.put("submissions", submissionCount);
            row.put("expected_submissions", enrollmentsByCourse.getOrDefault(courseId, List.of()).size());
            performance.add(row);
        }
        data.set("assignment_performance", performance);
        return new Result<>(true, data);
    }

    public Result<List<JsonNode>> proctorLogs(AccountPrincipal teacher) {
        Set<BigDecimal> courseIds = courseIds(ownedCourses(teacher));
        List<JsonNode> logs = store.read(EXAM_LOGS).stream()
                .filter(item -> includes(courseIds, item.path("course_id")) || isOwnedByTeacher(item, teacher))
                .toList();
        return new Result<>(true, logs);
    }

    private List<JsonNode> ownedCourses(AccountPrincipal teacher) {
        return store.read(COURSES).stream().filter(item -> isOwnedByTeacher(item, teacher)).toList();
    }

    private List<JsonNode> ownedAssignments(AccountPrincipal teacher, Set<BigDecimal> courseIds) {
        return store.read(ASSIGNMENTS).stream()
                .filter(item -> isOwnedByTeacher(item, teacher) || includes(courseIds, item.path("course_id")))
                .toList();
    }

    private JsonNode findOwnedCourse(AccountPrincipal teacher, long courseId) {
        return ownedCourses(teacher).stream()
                .filter(item -> hasId(item, "id", courseId))
                .findFirst()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Course not found."));
    }

    private List<StudentRecord> courseStudents(long courseId) {
        List<JsonNode> users = store.read(USERS);
        List<StudentRecord> students = new ArrayList<>();
        for (JsonNode enrollment : store.read(ENROLLMENTS)) {
            if (!hasId(enrollment, "course_id", courseId)) {
                continue;
            }
            String email = firstNonEmpty(
                    enrollment.path("user_email").asText(""),
                    enrollment.path("email").asText("")).toLowerCase(Locale.ROOT);
            Long enrollmentId = positiveInteger(enrollment.get("user_id"));
            JsonNode user = users.stream().filter(item ->
                    email.isEmpty() ? enrollmentId != null && hasId(item, "id", enrollmentId)
                            : email.equalsIgnoreCase(item.path("email").asText("")))
                    .findFirst().orElse(null);
            Long id = enrollmentId != null ? enrollmentId
                    : user == null ? null : positiveInteger(user.get("id"));
            String resolvedEmail = email.isEmpty() && user != null
                    ? user.path("email").asText("").toLowerCase(Locale.ROOT) : email;
            String name = firstNonEmpty(
                    user == null ? "" : user.path("name").asText(""),
                    enrollment.path("user_name").asText(""),
                    enrollment.path("student_name").asText(""),
                    resolvedEmail, "Student");
            if (id == null && resolvedEmail.isEmpty()) {
                continue;
            }
            boolean duplicate = students.stream().anyMatch(student ->
                    (id != null && id.equals(student.id()))
                            || (!resolvedEmail.isEmpty() && resolvedEmail.equals(student.email())));
            if (!duplicate) {
                students.add(new StudentRecord(id, resolvedEmail, name));
            }
        }
        return students;
    }

    private static boolean isOwnedByTeacher(JsonNode record, AccountPrincipal teacher) {
        return LegacyRecords.belongsTo(record, "teacher_id", "teacher_email", teacher);
    }

    private static Set<BigDecimal> courseIds(List<JsonNode> courses) {
        return ids(courses, "id");
    }

    private static Set<BigDecimal> ids(List<JsonNode> records, String field) {
        Set<BigDecimal> ids = new HashSet<>();
        for (JsonNode record : records) {
            BigDecimal id = number(record.path(field));
            if (id != null) {
                ids.add(id);
            }
        }
        return ids;
    }

    private static boolean includes(Set<BigDecimal> ids, JsonNode value) {
        BigDecimal id = number(value);
        return id != null && ids.contains(id);
    }

    private static boolean hasId(JsonNode record, String field, long id) {
        BigDecimal value = number(record.path(field));
        return value != null && value.compareTo(BigDecimal.valueOf(id)) == 0;
    }

    private static long nextId(List<JsonNode> records, String field) {
        long max = 0;
        for (JsonNode record : records) {
            BigDecimal value = number(record.path(field));
            if (value == null || value.stripTrailingZeros().scale() > 0) {
                throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE,
                        "Application data is temporarily unavailable.");
            }
            try {
                max = Math.max(max, value.longValueExact());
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

    private static Long positiveInteger(JsonNode value) {
        BigDecimal number = number(value);
        if (value != null && value.isBoolean()) {
            number = value.booleanValue() ? BigDecimal.ONE : BigDecimal.ZERO;
        }
        if (number == null || number.stripTrailingZeros().scale() > 0) {
            return null;
        }
        try {
            long result = number.longValueExact();
            return result > 0 && result <= 9_007_199_254_740_991L ? result : null;
        } catch (ArithmeticException exception) {
            return null;
        }
    }

    private static Long positiveInteger(String value) {
        try {
            return positiveInteger(JsonNodeFactory.instance.numberNode(new BigDecimal(value)));
        } catch (NumberFormatException | NullPointerException exception) {
            return null;
        }
    }

    private static boolean validDate(String value) {
        if (value == null || !value.matches("\\d{4}-\\d{2}-\\d{2}")) {
            return false;
        }
        try {
            LocalDate.parse(value);
            return true;
        } catch (DateTimeParseException exception) {
            return false;
        }
    }

    private static String trimmedOr(JsonNode value, String fallback) {
        return value != null && value.isTextual() && !value.textValue().trim().isEmpty()
                ? value.textValue().trim() : fallback;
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

    private static boolean hasText(String value) {
        return value != null && !value.isEmpty();
    }

    private static String firstNonEmpty(String... values) {
        for (String value : values) {
            if (value != null && !value.isEmpty()) {
                return value;
            }
        }
        return "";
    }

    private static long roundPercent(long value, long total) {
        return BigDecimal.valueOf(value).multiply(BigDecimal.valueOf(100))
                .divide(BigDecimal.valueOf(total), 0, RoundingMode.HALF_UP).longValue();
    }

    private static BigDecimal averageScore(List<BigDecimal> scores) {
        BigDecimal total = scores.stream().reduce(BigDecimal.ZERO, BigDecimal::add);
        return total.divide(BigDecimal.valueOf(scores.size()), 1, RoundingMode.HALF_UP);
    }

    private record StudentRecord(Long id, String email, String name) {
    }

    private record ReportAttendance(String date, BigDecimal courseId, String courseTitle, String status) {
    }

    private static final class Totals {
        private final String title;
        private long present;
        private long total;

        private Totals() {
            this("");
        }

        private Totals(String title) {
            this.title = title;
        }
    }
}
