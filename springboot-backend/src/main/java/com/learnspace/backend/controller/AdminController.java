package com.learnspace.backend.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.learnspace.backend.dto.AdminDtos.MessageResponse;
import com.learnspace.backend.dto.AdminDtos.MutationResponse;
import com.learnspace.backend.dto.AdminDtos.Result;
import com.learnspace.backend.dto.AdminDtos.StatusResponse;
import com.learnspace.backend.service.AdminService;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/admin")
@ConditionalOnProperty(name = "learnspace.legacy.directory")
public class AdminController {

    private final AdminService admin;

    public AdminController(AdminService admin) {
        this.admin = admin;
    }

    @GetMapping("/stats")
    Result<ObjectNode> statistics() {
        return admin.statistics();
    }

    @GetMapping("/students")
    Result<ArrayNode> students() {
        return admin.students();
    }

    @PostMapping("/students/toggle-status")
    StatusResponse toggleStudentStatus(@RequestBody(required = false) JsonNode body) {
        return admin.toggleStudentStatus(body);
    }

    @GetMapping("/teachers")
    Result<ArrayNode> teachers() {
        return admin.teachers();
    }

    @PostMapping("/teachers/toggle-status")
    StatusResponse toggleTeacherStatus(@RequestBody(required = false) JsonNode body) {
        return admin.toggleTeacherStatus(body);
    }

    @GetMapping("/courses")
    Result<ArrayNode> courses() {
        return admin.courses();
    }

    @PostMapping("/courses")
    @ResponseStatus(HttpStatus.CREATED)
    MutationResponse<JsonNode> createCourse(@RequestBody(required = false) JsonNode body) {
        return admin.createCourse(body);
    }

    @PutMapping("/courses/{id}/status")
    MutationResponse<JsonNode> updateCourseStatus(
            @PathVariable String id,
            @RequestBody(required = false) JsonNode body) {
        return admin.updateCourseStatus(id, body);
    }

    @DeleteMapping("/courses/{id}")
    MessageResponse deleteCourse(@PathVariable String id) {
        return admin.deleteCourse(id);
    }

    @GetMapping("/categories")
    Result<ArrayNode> categories() {
        return admin.categories();
    }

    @PostMapping("/categories")
    @ResponseStatus(HttpStatus.CREATED)
    MutationResponse<JsonNode> createCategory(@RequestBody(required = false) JsonNode body) {
        return admin.createCategory(body);
    }

    @DeleteMapping("/categories/{id}")
    MessageResponse deleteCategory(@PathVariable String id) {
        return admin.deleteCategory(id);
    }

    @GetMapping("/enrollments")
    Result<ArrayNode> enrollments() {
        return admin.enrollments();
    }

    @GetMapping("/assignments")
    Result<ArrayNode> assignments() {
        return admin.assignments();
    }

    @GetMapping("/reports")
    Result<ObjectNode> reports() {
        return admin.reports();
    }

    @GetMapping("/notifications")
    Result<ArrayNode> notifications() {
        return admin.notifications();
    }

    @PostMapping("/notifications")
    @ResponseStatus(HttpStatus.CREATED)
    MutationResponse<JsonNode> createNotification(@RequestBody(required = false) JsonNode body) {
        return admin.createNotification(body);
    }

    @GetMapping("/settings")
    Result<ObjectNode> settings() {
        return admin.settings();
    }

    @PostMapping("/settings")
    MutationResponse<ObjectNode> saveSettings(@RequestBody(required = false) JsonNode body) {
        return admin.saveSettings(body);
    }
}
