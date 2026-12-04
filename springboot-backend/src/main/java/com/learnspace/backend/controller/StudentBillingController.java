package com.learnspace.backend.controller;

import com.learnspace.backend.dto.StudentDtos.BillingResponse;
import com.learnspace.backend.security.AccountPrincipal;
import com.learnspace.backend.service.StudentBillingService;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/students/billing")
public class StudentBillingController {

    private final StudentBillingService billing;

    public StudentBillingController(StudentBillingService billing) {
        this.billing = billing;
    }

    @GetMapping
    BillingResponse getBilling(@AuthenticationPrincipal AccountPrincipal student) {
        return billing.getBilling(student);
    }
}
