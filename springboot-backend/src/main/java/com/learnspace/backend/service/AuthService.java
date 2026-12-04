package com.learnspace.backend.service;

import static com.learnspace.backend.repository.LegacyReadStore.Dataset.SETTINGS;
import static com.learnspace.backend.repository.LegacyReadStore.Dataset.USERS;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.learnspace.backend.dto.AuthDtos.AuthResponse;
import com.learnspace.backend.dto.AuthDtos.LoginRequest;
import com.learnspace.backend.dto.AuthDtos.RegistrationRequest;
import com.learnspace.backend.dto.AuthDtos.UserView;
import com.learnspace.backend.entity.User;
import com.learnspace.backend.exception.ApiException;
import com.learnspace.backend.repository.LegacyReadStore;
import com.learnspace.backend.repository.UserRepository;
import com.learnspace.backend.security.JwtService;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.bcrypt.BCrypt;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AuthService {

    private static final Set<String> ROLES = Set.of("student", "teacher", "admin");
    private static final String DUPLICATE_EMAIL = "An account with this email already exists.";

    private final UserRepository users;
    private final JwtService jwt;
    private final boolean registrationOpen;
    private final ObjectProvider<LegacyReadStore> legacyStore;
    private final BCryptPasswordEncoder passwords = new BCryptPasswordEncoder(10);

    @Autowired
    public AuthService(UserRepository users, JwtService jwt,
                       @Value("${learnspace.auth.registration-open}") boolean registrationOpen,
                       ObjectProvider<LegacyReadStore> legacyStore) {
        this.users = users;
        this.jwt = jwt;
        this.registrationOpen = registrationOpen;
        this.legacyStore = legacyStore;
    }

    public AuthService(UserRepository users, JwtService jwt, boolean registrationOpen) {
        this(users, jwt, registrationOpen, null);
    }

    @Transactional
    public synchronized AuthResponse register(RegistrationRequest request, boolean teacher) {
        var dob = RegistrationValidator.validate(request);
        if (!isRegistrationOpen()) {
            throw new ApiException(HttpStatus.FORBIDDEN,
                    (teacher ? "Teacher" : "Student") + " registration is currently closed.");
        }
        String designation = request.designation() == null ? "" : request.designation();
        if (teacher) {
            designation = designation.strip();
        }
        if ((teacher && designation.isEmpty()) || designation.length() > 100) {
            throw RegistrationValidator.invalid("Designation is required and must be 100 characters or fewer.");
        }
        if (designation.isEmpty()) {
            designation = "Student";
        }
        var qualifications = teacher ? RegistrationValidator.qualifications(request.degrees())
                : JsonNodeFactory.instance.arrayNode();
        String email = normalize(request.email());
        LegacyReadStore store = legacyStore == null ? null : legacyStore.getIfAvailable();
        boolean mirrorUsers = store != null && !store.usesPostgresUsers();
        List<JsonNode> legacyUsers = !mirrorUsers ? new ArrayList<>() : new ArrayList<>(store.read(USERS));
        if (users.findFirstByEmailIgnoreCaseOrderByIdAsc(email).isPresent()
                || legacyUsers.stream().anyMatch(user -> email.equals(normalize(user.path("email").asText(""))))) {
            throw RegistrationValidator.invalid(DUPLICATE_EMAIL);
        }
        User user = new User(request.name().strip(), email, passwords.encode(request.password()), request.phone(),
                dob, designation, teacher ? "teacher" : "student", !teacher, qualifications);
        try {
            user = users.saveAndFlush(user);
        } catch (DataIntegrityViolationException exception) {
            if (exception.getCause() instanceof ConstraintViolationException violation
                    && "users_email_key".equals(violation.getConstraintName())) {
                throw RegistrationValidator.invalid(DUPLICATE_EMAIL);
            }
            throw exception;
        }
        if (mirrorUsers) {
            legacyUsers.add(legacyUser(user));
            store.write(USERS, legacyUsers);
        }
        return new AuthResponse(true, teacher
                ? "Your teacher application was submitted. An administrator must approve your account before you can sign in."
                : "Registration successful! Your account is active.", null,
                new UserView(user.getId(), user.getName(), user.getEmail(),
                        teacher ? null : user.getDesignation(), user.getRole(), teacher ? Boolean.FALSE : null));
    }

    private boolean isRegistrationOpen() {
        LegacyReadStore store = legacyStore == null ? null : legacyStore.getIfAvailable();
        if (store != null) {
            JsonNode configured = store.readObject(SETTINGS).get("registration_open");
            if (configured != null && configured.isBoolean()) {
                return configured.booleanValue();
            }
        }
        return registrationOpen;
    }

    private static ObjectNode legacyUser(User user) {
        ObjectNode record = JsonNodeFactory.instance.objectNode();
        record.put("id", user.getId());
        record.put("name", user.getName());
        record.put("email", user.getEmail());
        record.put("password_hash", user.getPasswordHash());
        if (user.getPhone() == null) {
            record.put("phone", "");
        } else {
            record.put("phone", user.getPhone());
        }
        if (user.getDob() == null) {
            record.putNull("dob");
        } else {
            record.put("dob", user.getDob().toString());
        }
        record.put("designation", user.getDesignation());
        record.put("role", user.getRole());
        record.put("is_active", !Boolean.FALSE.equals(user.getIsActive()));
        JsonNode qualifications = user.getQualifications();
        record.set("qualifications", qualifications != null && qualifications.isArray()
                ? qualifications : JsonNodeFactory.instance.arrayNode());
        Instant createdAt = user.getCreatedAt();
        record.put("created_at", (createdAt == null ? Instant.now() : createdAt).toString());
        return record;
    }

    @Transactional(readOnly = true)
    public AuthResponse login(LoginRequest request, boolean adminOnly) {
        if (request.email() == null || request.email().isBlank()
                || request.password() == null || request.password().isEmpty()) {
            throw RegistrationValidator.invalid(adminOnly ? "Email and password are required."
                    : "Email and password are required fields.");
        }
        User user = users.findFirstByEmailIgnoreCaseOrderByIdAsc(normalize(request.email())).orElse(null);
        boolean available = user != null && !Boolean.FALSE.equals(user.getIsActive())
                && user.getPasswordHash() != null && !user.getPasswordHash().isEmpty();
        if (adminOnly && (!available || !"admin".equals(user.getRole()))) {
            throw new ApiException(HttpStatus.FORBIDDEN, "Access denied: Not an administrator account.");
        }
        if (!available || !matches(request.password(), user.getPasswordHash())) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, adminOnly ? "Invalid credentials."
                    : "Invalid credentials. Please verify your email and password.");
        }
        if (user.getRole() == null || !ROLES.contains(user.getRole())) {
            throw new ApiException(HttpStatus.FORBIDDEN, "This account does not have an authorized role.");
        }
        String designation = user.getDesignation();
        if (designation == null || designation.isEmpty()) {
            designation = adminOnly ? "Administrator" : "Student";
        }
        return new AuthResponse(true, adminOnly ? "Admin authentication successful." : "Login successful!",
                jwt.issue(user), new UserView(user.getId(), user.getName(), user.getEmail(), designation,
                        user.getRole(), null));
    }

    private static boolean matches(String password, String hash) {
        byte[] bytes = password.getBytes(StandardCharsets.UTF_8);
        // bcryptjs uses the first 72 UTF-8 bytes, including for legacy long passwords.
        try {
            return BCrypt.checkpw(bytes.length > 72 ? Arrays.copyOf(bytes, 72) : bytes, hash);
        } catch (IllegalArgumentException exception) {
            return false;
        }
    }

    private static String normalize(String email) {
        return email.strip().toLowerCase(Locale.ROOT);
    }
}
