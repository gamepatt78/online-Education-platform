package com.learnspace.backend.controller;

import com.learnspace.backend.security.AccountPrincipal;
import com.learnspace.backend.service.OfficialExamService;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
public class OfficialExamController {
    private final OfficialExamService exams;

    public OfficialExamController(OfficialExamService exams) {
        this.exams = exams;
    }

    @PostMapping("/api/teachers/official-exams")
    @ResponseStatus(HttpStatus.CREATED)
    public Object create(@AuthenticationPrincipal AccountPrincipal account, @RequestBody OfficialExamService.CreateExam body) {
        return exams.create(account, body);
    }

    @GetMapping({"/api/teachers/official-exams", "/api/admin/official-exams"})
    public Object staffList(@AuthenticationPrincipal AccountPrincipal account) {
        return exams.staffExams(account);
    }

    @GetMapping({"/api/teachers/official-exams/{id}", "/api/admin/official-exams/{id}"})
    public Object details(@AuthenticationPrincipal AccountPrincipal account, @PathVariable long id) {
        return exams.staffDetails(account, id);
    }

    @PutMapping({"/api/teachers/official-exams/{id}/questions", "/api/admin/official-exams/{id}/questions"})
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void edit(@AuthenticationPrincipal AccountPrincipal account, @PathVariable long id,
                     @RequestBody List<OfficialExamService.Question> questions) {
        exams.editQuestions(account, id, questions);
    }

    @PostMapping({"/api/teachers/official-exams/{id}/publish", "/api/admin/official-exams/{id}/publish"})
    public Object publish(@AuthenticationPrincipal AccountPrincipal account, @PathVariable long id) {
        return exams.publish(account, id);
    }

    @GetMapping("/api/students/official-exams")
    public Object studentList(@AuthenticationPrincipal AccountPrincipal account) {
        return exams.studentExams(account);
    }

    @PostMapping("/api/students/official-exams/{id}/start")
    public Object start(@AuthenticationPrincipal AccountPrincipal account, @PathVariable long id) {
        return exams.start(account, id);
    }

    @PutMapping("/api/students/official-exams/{id}/answer")
    public Object answer(@AuthenticationPrincipal AccountPrincipal account, @PathVariable long id,
                         @RequestBody OfficialExamService.Answer body) {
        return exams.answer(account, id, body);
    }

    @PostMapping("/api/students/official-exams/{id}/submit")
    public Object submit(@AuthenticationPrincipal AccountPrincipal account, @PathVariable long id) {
        return exams.submit(account, id);
    }

    @GetMapping("/api/students/official-exams/{id}/result")
    public Object result(@AuthenticationPrincipal AccountPrincipal account, @PathVariable long id) {
        return exams.result(account, id);
    }
}
