package com.learnspace.backend.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.learnspace.backend.dto.StudentDtos.ProfileUpdateResponse;
import com.learnspace.backend.dto.StudentDtos.StudentProfile;
import com.learnspace.backend.entity.User;
import com.learnspace.backend.exception.ApiException;
import com.learnspace.backend.repository.LegacyReadStore;
import com.learnspace.backend.repository.UserRepository;
import com.learnspace.backend.security.AccountPrincipal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import static com.learnspace.backend.repository.LegacyReadStore.Dataset.USERS;

@Service
public class StudentProfileService {

    private final UserRepository users;
    private final ObjectProvider<LegacyReadStore> legacyStore;

    public StudentProfileService(UserRepository users, ObjectProvider<LegacyReadStore> legacyStore) {
        this.users = users;
        this.legacyStore = legacyStore;
    }

    @Transactional(readOnly = true)
    public StudentProfile getProfile(AccountPrincipal student) {
        User user = findStudent(student);
        return profile(user);
    }

    @Transactional
    public ProfileUpdateResponse updateProfile(AccountPrincipal student, JsonNode body) {
        String name = requiredText(body == null ? null : body.path("name"));
        String phone = requiredText(body == null ? null : body.path("phone"));
        String dobText = requiredText(body == null ? null : body.path("dob"));
        String designation = requiredText(body == null ? null : body.path("designation"));

        if (name.isEmpty() || name.length() > 60) {
            throw new ApiException(HttpStatus.BAD_REQUEST,
                    "Name is required and must be 60 characters or fewer.");
        }
        if (!phone.matches("^[6-9]\\d{9}$")) {
            throw new ApiException(HttpStatus.BAD_REQUEST,
                    "Phone number must be a 10-digit Indian mobile number starting with 6, 7, 8, or 9.");
        }
        LocalDate dob = validDateOfBirth(dobText);
        if (designation.isEmpty() || designation.length() > 100) {
            throw new ApiException(HttpStatus.BAD_REQUEST,
                    "Designation is required and must be 100 characters or fewer.");
        }

        User user = findStudent(student);
        user.updateProfile(name, phone, dob, designation);
        syncLegacyProfile(user);
        return new ProfileUpdateResponse(true, "Profile updated successfully.", profile(user));
    }

    private void syncLegacyProfile(User user) {
        LegacyReadStore store = legacyStore.getIfAvailable();
        if (store == null || store.usesPostgresUsers()) {
            return;
        }

        List<JsonNode> records = new ArrayList<>(store.read(USERS));
        boolean found = false;
        for (JsonNode record : records) {
            if (record instanceof ObjectNode legacyUser && matchesLegacyUser(legacyUser, user)) {
                updateLegacyProfile(legacyUser, user);
                found = true;
            }
        }
        if (!found) {
            records.add(legacyUser(user));
        }
        store.write(USERS, records);
    }

    private static boolean matchesLegacyUser(ObjectNode record, User user) {
        return record.path("id").asInt(Integer.MIN_VALUE) == user.getId()
                || user.getEmail().equalsIgnoreCase(record.path("email").asText(""));
    }

    private static void updateLegacyProfile(ObjectNode record, User user) {
        record.put("name", user.getName());
        record.put("phone", user.getPhone() == null ? "" : user.getPhone());
        if (user.getDob() == null) {
            record.putNull("dob");
        } else {
            record.put("dob", user.getDob().toString());
        }
        record.put("designation", user.getDesignation() == null ? "" : user.getDesignation());
    }

    private static ObjectNode legacyUser(User user) {
        ObjectNode record = JsonNodeFactory.instance.objectNode();
        record.put("id", user.getId());
        record.put("name", user.getName());
        record.put("email", user.getEmail());
        record.put("password_hash", user.getPasswordHash());
        record.put("phone", user.getPhone() == null ? "" : user.getPhone());
        if (user.getDob() == null) {
            record.putNull("dob");
        } else {
            record.put("dob", user.getDob().toString());
        }
        record.put("designation", user.getDesignation() == null ? "" : user.getDesignation());
        record.put("role", user.getRole());
        record.put("is_active", !Boolean.FALSE.equals(user.getIsActive()));
        JsonNode qualifications = user.getQualifications();
        record.set("qualifications", qualifications != null && qualifications.isArray()
                ? qualifications : JsonNodeFactory.instance.arrayNode());
        if (user.getCreatedAt() != null) {
            record.put("created_at", user.getCreatedAt().toString());
        }
        return record;
    }

    private User findStudent(AccountPrincipal student) {
        return users.findFirstByEmailIgnoreCaseOrderByIdAsc(student.email())
                .filter(user -> user.getRole() != null
                        && "student".equals(user.getRole().toLowerCase(Locale.ROOT)))
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Student profile not found."));
    }

    private static StudentProfile profile(User user) {
        String designation = user.getDesignation();
        return new StudentProfile(user.getId(), value(user.getName()), value(user.getEmail()),
                value(user.getPhone()), user.getDob() == null ? "" : user.getDob().toString(),
                designation == null || designation.isEmpty() ? "Student" : designation);
    }

    private static String value(String value) {
        return value == null ? "" : value;
    }

    private static String requiredText(JsonNode value) {
        return value != null && value.isTextual() ? value.textValue().trim() : "";
    }

    private static LocalDate validDateOfBirth(String value) {
        if (!value.matches("^\\d{4}-\\d{2}-\\d{2}$")) {
            throw invalidDateOfBirth();
        }
        try {
            LocalDate dob = LocalDate.parse(value);
            if (dob.isAfter(LocalDate.now(ZoneId.of("Asia/Kolkata")))) {
                throw invalidDateOfBirth();
            }
            return dob;
        } catch (DateTimeParseException exception) {
            throw invalidDateOfBirth();
        }
    }

    private static ApiException invalidDateOfBirth() {
        return new ApiException(HttpStatus.BAD_REQUEST,
                "Enter a valid date of birth that is not in the future.");
    }
}
