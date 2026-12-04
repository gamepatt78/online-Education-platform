package com.learnspace.backend.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.learnspace.backend.dto.AcademicDtos.MessageResponse;
import com.learnspace.backend.dto.AcademicDtos.MonitorResult;
import com.learnspace.backend.service.AcademicService;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.CacheControl;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import com.learnspace.backend.security.AccountPrincipal;

@RestController
@ConditionalOnProperty(name = "learnspace.legacy.directory")
public class AcademicController {

    private final AcademicService academic;

    public AcademicController(AcademicService academic) {
        this.academic = academic;
    }

    @PostMapping({"/api/feedback", "/submit-feedback"})
    MessageResponse feedback(
            @AuthenticationPrincipal AccountPrincipal student,
            @RequestBody(required = false) JsonNode body) {
        return academic.submitFeedback(student, body);
    }

    @PostMapping({"/api/admission", "/submit-admission"})
    MessageResponse admission(@RequestBody(required = false) JsonNode body) {
        return academic.submitAdmission(body);
    }

    @PostMapping({"/api/log", "/monitor-event"})
    MonitorResult logEvent(
            @AuthenticationPrincipal AccountPrincipal student,
            @RequestBody(required = false) JsonNode body) {
        return academic.logMonitorEvent(student, body);
    }

    @GetMapping("/api/logs/images/{name}")
    ResponseEntity<byte[]> image(@PathVariable String name) {
        var image = academic.monitorImage(name);
        return ResponseEntity.ok().contentType(MediaType.parseMediaType(image.contentType()))
                .cacheControl(CacheControl.noStore()).body(image.bytes());
    }

    @GetMapping(value = "/api/logs", produces = MediaType.APPLICATION_JSON_VALUE)
    JsonNode logs() {
        return academic.examLogs();
    }
}
