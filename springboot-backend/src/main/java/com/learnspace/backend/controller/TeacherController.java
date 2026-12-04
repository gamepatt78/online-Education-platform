package com.learnspace.backend.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.learnspace.backend.dto.TeacherDtos.MutationResponse;
import com.learnspace.backend.dto.TeacherDtos.Result;
import com.learnspace.backend.security.AccountPrincipal;
import com.learnspace.backend.service.TeacherService;
import java.util.List;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/teachers")
@ConditionalOnProperty(name = "learnspace.legacy.directory")
public class TeacherController {

    private final TeacherService teachers;

    public TeacherController(TeacherService teachers) {
        this.teachers = teachers;
    }

    @GetMapping("/dashboard")
    Result<ObjectNode> dashboard(@AuthenticationPrincipal AccountPrincipal teacher) {
        return teachers.dashboard(teacher);
    }

    @GetMapping("/courses")
    Result<List<JsonNode>> courses(@AuthenticationPrincipal AccountPrincipal teacher) {
        return teachers.courses(teacher);
    }

    @PostMapping("/courses")
    @ResponseStatus(HttpStatus.CREATED)
    MutationResponse<JsonNode> createCourse(
            @AuthenticationPrincipal AccountPrincipal teacher,
            @RequestBody(required = false) JsonNode body) {
        return teachers.createCourse(teacher, body);
    }

    @GetMapping("/assignments")
    Result<List<JsonNode>> assignments(@AuthenticationPrincipal AccountPrincipal teacher) {
        return teachers.assignments(teacher);
    }

    @PostMapping("/assignments")
    @ResponseStatus(HttpStatus.CREATED)
    MutationResponse<JsonNode> createAssignment(
            @AuthenticationPrincipal AccountPrincipal teacher,
            @RequestBody(required = false) JsonNode body) {
        return teachers.createAssignment(teacher, body);
    }

    @GetMapping("/students")
    Result<List<JsonNode>> students(@AuthenticationPrincipal AccountPrincipal teacher) {
        return teachers.students(teacher);
    }

    @GetMapping("/attendance")
    Result<ObjectNode> attendance(
            @AuthenticationPrincipal AccountPrincipal teacher,
            @RequestParam(name = "course_id", required = false) String courseId,
            @RequestParam(required = false) String date) {
        return teachers.attendance(teacher, courseId, date);
    }

    @PostMapping("/attendance")
    MutationResponse<JsonNode> saveAttendance(
            @AuthenticationPrincipal AccountPrincipal teacher,
            @RequestBody(required = false) JsonNode body) {
        return teachers.saveAttendance(teacher, body);
    }

    @GetMapping("/reports")
    Result<ObjectNode> reports(
            @AuthenticationPrincipal AccountPrincipal teacher,
            @RequestParam(name = "start_date", required = false) String startDate,
            @RequestParam(name = "end_date", required = false) String endDate) {
        return teachers.reports(teacher, startDate, endDate);
    }

    @GetMapping("/proctor-logs")
    Result<List<JsonNode>> proctorLogs(@AuthenticationPrincipal AccountPrincipal teacher) {
        return teachers.proctorLogs(teacher);
    }
}
