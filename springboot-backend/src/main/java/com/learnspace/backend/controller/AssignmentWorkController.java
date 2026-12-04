package com.learnspace.backend.controller;

import com.learnspace.backend.security.AccountPrincipal;
import com.learnspace.backend.service.AssignmentWorkService;
import com.learnspace.backend.service.AssignmentAttachmentService;
import java.io.IOException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

@RestController
public class AssignmentWorkController {
    private final AssignmentWorkService work;
    private final AssignmentAttachmentService attachments;

    public AssignmentWorkController(AssignmentWorkService work, AssignmentAttachmentService attachments) {
        this.work = work;
        this.attachments = attachments;
    }

    public record Submission(String text) {}
    public record Review(Integer grade, String feedback) {}

    @GetMapping("/api/students/assignments")
    public Object assignments(@AuthenticationPrincipal AccountPrincipal student) {
        return work.list(student);
    }

    @GetMapping("/api/students/assignment-work")
    public Object submissions(@AuthenticationPrincipal AccountPrincipal student) {
        return work.ownWork(student);
    }

    @PostMapping(path = "/api/students/assignments/{id}/submissions", consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public void submit(@AuthenticationPrincipal AccountPrincipal student, @PathVariable long id, @RequestBody Submission body) {
        work.submit(student, id, body.text());
    }

    @PostMapping(path = "/api/students/assignments/{id}/submissions", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public void submitWithAttachment(@AuthenticationPrincipal AccountPrincipal student, @PathVariable long id,
                                     @RequestParam String text, @RequestParam MultipartFile file) throws IOException {
        attachments.submit(student, id, text, file);
    }

    @GetMapping("/api/students/assignments/{id}/attachment")
    public ResponseEntity<byte[]> studentDownload(@AuthenticationPrincipal AccountPrincipal student, @PathVariable long id) {
        return download(student, id, student.id());
    }

    @GetMapping({"/api/teachers/assignments/{id}/submissions/{studentId}/attachment",
                 "/api/admin/assignments/{id}/submissions/{studentId}/attachment"})
    public ResponseEntity<byte[]> staffDownload(@AuthenticationPrincipal AccountPrincipal staff, @PathVariable long id,
                                               @PathVariable int studentId) {
        return download(staff, id, studentId);
    }

    private ResponseEntity<byte[]> download(AccountPrincipal account, long id, int student) {
        var attachment = attachments.download(account, id, student);
        String extension = switch (attachment.type()) {
            case "image/png" -> "png";
            case "image/jpeg" -> "jpg";
            default -> "pdf";
        };
        return ResponseEntity.ok().contentType(MediaType.parseMediaType(attachment.type()))
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"submission." + extension + "\"")
                .header(HttpHeaders.CACHE_CONTROL, "no-store").body(attachment.bytes());
    }
    @GetMapping({"/api/teachers/assignments/{id}/submissions", "/api/admin/assignments/{id}/submissions"})
    public Object review(@AuthenticationPrincipal AccountPrincipal staff, @PathVariable long id) {
        return work.review(staff, id);
    }

    @PutMapping("/api/teachers/assignments/{id}/submissions/{studentId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void grade(@AuthenticationPrincipal AccountPrincipal teacher, @PathVariable long id,
                      @PathVariable int studentId, @RequestBody Review body) {
        work.grade(teacher, id, studentId, body.grade(), body.feedback());
    }
}
