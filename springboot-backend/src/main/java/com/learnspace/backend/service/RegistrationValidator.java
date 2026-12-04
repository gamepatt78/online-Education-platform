package com.learnspace.backend.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.learnspace.backend.dto.AuthDtos.RegistrationRequest;
import com.learnspace.backend.exception.ApiException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.stream.Stream;
import org.springframework.http.HttpStatus;

final class RegistrationValidator {

    private static final ZoneId INDIA = ZoneId.of("Asia/Kolkata");

    private RegistrationValidator() {
    }

    static LocalDate validate(RegistrationRequest request) {
        if (Stream.of(request.name(), request.email(), request.phone(), request.dob(), request.password())
                .anyMatch(value -> value == null || value.isBlank())) {
            throw invalid("Name, email, phone number, date of birth, and password are required.");
        }
        String email = request.email().strip();
        if (request.name().strip().length() > 60 || email.length() > 254
                || !email.matches("(?U)[^\\s@]+@[^\\s@]+\\.[^\\s@]+")) {
            throw invalid("Enter a valid name and email address.");
        }
        if (request.password().length() < 8 || request.password().getBytes(StandardCharsets.UTF_8).length > 72) {
            throw invalid("Password must be at least 8 characters and no more than 72 bytes.");
        }
        if (request.confirmPassword() != null && !request.password().equals(request.confirmPassword().textValue())) {
            throw invalid("Passwords do not match.");
        }
        if (!request.phone().matches("[6-9][0-9]{9}")) {
            throw invalid("Phone number must be a 10-digit Indian mobile number starting with 6, 7, 8, or 9.");
        }
        LocalDate dob;
        try {
            if (!request.dob().matches("[0-9]{4}-[0-9]{2}-[0-9]{2}")) {
                throw invalid("Enter a valid date of birth.");
            }
            dob = LocalDate.parse(request.dob());
            if (dob.getYear() < 1) {
                throw invalid("Enter a valid date of birth.");
            }
        } catch (DateTimeParseException exception) {
            throw invalid("Enter a valid date of birth.");
        }
        if (dob.isAfter(LocalDate.now(INDIA))) {
            throw invalid("Date of birth cannot be in the future.");
        }
        return dob;
    }

    static ArrayNode qualifications(JsonNode degrees) {
        ArrayNode qualifications = JsonNodeFactory.instance.arrayNode();
        if (degrees == null) {
            return qualifications;
        }
        if (!degrees.isArray() || degrees.size() > 10) {
            throw invalidQualifications();
        }
        int currentYear = LocalDate.now().getYear();
        for (JsonNode item : degrees) {
            if (!item.isObject()) {
                throw invalidQualifications();
            }
            String degree = item.path("degree").asText("").strip();
            String university = item.path("university").asText("").strip();
            String year = item.path("year").asText("").strip();
            if ((!item.path("degree").isTextual() && !item.path("degree").isMissingNode()
                    && !item.path("degree").isNull()) || (!item.path("university").isTextual()
                    && !item.path("university").isMissingNode() && !item.path("university").isNull())) {
                throw invalidQualifications();
            }
            if (degree.isEmpty() && university.isEmpty() && year.isEmpty()) {
                continue;
            }
            if (degree.isEmpty() || degree.length() > 120 || university.isEmpty() || university.length() > 200
                    || !year.matches("[0-9]{4}")) {
                throw invalidQualifications();
            }
            int yearNumber = Integer.parseInt(year);
            if (yearNumber < 1950 || yearNumber > currentYear) {
                throw invalidQualifications();
            }
            qualifications.addObject().put("degree", degree).put("university", university).put("year", yearNumber);
        }
        return qualifications;
    }

    static ApiException invalid(String message) {
        return new ApiException(HttpStatus.BAD_REQUEST, message);
    }

    private static ApiException invalidQualifications() {
        return invalid("Enter complete degree, university, and valid year details for each qualification.");
    }
}
