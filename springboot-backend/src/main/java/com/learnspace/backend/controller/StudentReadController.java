package com.learnspace.backend.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.learnspace.backend.dto.StudentDtos.Catalog;
import com.learnspace.backend.dto.StudentDtos.CertificateIssue;
import com.learnspace.backend.dto.StudentDtos.Dashboard;
import com.learnspace.backend.dto.StudentDtos.EnrollmentResponse;
import com.learnspace.backend.dto.StudentDtos.ExamResultSaveResponse;
import com.learnspace.backend.dto.StudentDtos.ProgressResponse;
import com.learnspace.backend.dto.StudentDtos.Result;
import com.learnspace.backend.security.AccountPrincipal;
import com.learnspace.backend.service.StudentAssessmentService;
import com.learnspace.backend.service.StudentReadService;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/students")
@ConditionalOnProperty(name = "learnspace.legacy.directory")
public class StudentReadController {

    private final StudentReadService students;
    private final StudentAssessmentService assessments;

    public StudentReadController(StudentReadService students, StudentAssessmentService assessments) {
        this.students = students;
        this.assessments = assessments;
    }

    @GetMapping("/dashboard")
    Result<Dashboard> dashboard(@AuthenticationPrincipal AccountPrincipal student) {
        return new Result<>(true, students.dashboard(student));
    }

    @GetMapping("/courses")
    Catalog courses(@AuthenticationPrincipal AccountPrincipal student) {
        return students.catalog(student);
    }

    @GetMapping("/progress/{courseId}")
    ProgressResponse progress(
            @AuthenticationPrincipal AccountPrincipal student,
            @PathVariable String courseId) {
        return students.progress(student, courseId);
    }

    @PostMapping("/enroll")
    @ResponseStatus(HttpStatus.CREATED)
    EnrollmentResponse enroll(
            @AuthenticationPrincipal AccountPrincipal student,
            @RequestBody(required = false) JsonNode body) {
        JsonNode courseId = body == null ? null : body.path("courseId");
        return students.enroll(student, courseId);
    }

    @GetMapping("/exam-results")
    Result<?> examResults(@AuthenticationPrincipal AccountPrincipal student) {
        return assessments.examResults(student);
    }

    @PostMapping("/exam-results")
    @ResponseStatus(HttpStatus.CREATED)
    ExamResultSaveResponse submitExamResult(
            @AuthenticationPrincipal AccountPrincipal student,
            @RequestBody(required = false) JsonNode body) {
        return assessments.submitExamResult(student, body);
    }

    @GetMapping("/certificates")
    Result<?> certificates(@AuthenticationPrincipal AccountPrincipal student) {
        return assessments.certificates(student);
    }

    @PostMapping("/certificates")
    ResponseEntity<Result<JsonNode>> issueCertificate(
            @AuthenticationPrincipal AccountPrincipal student,
            @RequestBody(required = false) JsonNode body) {
        JsonNode courseId = body == null ? null : body.path("courseId");
        CertificateIssue issue = assessments.issueCertificate(student, courseId);
        HttpStatus status = issue.created() ? HttpStatus.CREATED : HttpStatus.OK;
        return ResponseEntity.status(status).body(new Result<>(true, issue.data()));
    }

    @GetMapping("/certificate/{courseId}")
    Result<?> certificate(
            @AuthenticationPrincipal AccountPrincipal student,
            @PathVariable String courseId) {
        return assessments.certificate(student, courseId);
    }
}
