package com.learnspace.backend.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.learnspace.backend.dto.StudentDtos.ProfileUpdateResponse;
import com.learnspace.backend.dto.StudentDtos.Result;
import com.learnspace.backend.dto.StudentDtos.StudentProfile;
import com.learnspace.backend.security.AccountPrincipal;
import com.learnspace.backend.service.StudentProfileService;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/students/profile")
public class StudentProfileController {

    private final StudentProfileService profiles;

    public StudentProfileController(StudentProfileService profiles) {
        this.profiles = profiles;
    }

    @GetMapping
    Result<StudentProfile> getProfile(@AuthenticationPrincipal AccountPrincipal student) {
        return new Result<>(true, profiles.getProfile(student));
    }

    @PutMapping
    ProfileUpdateResponse updateProfile(
            @AuthenticationPrincipal AccountPrincipal student,
            @RequestBody(required = false) JsonNode body) {
        return profiles.updateProfile(student, body);
    }
}
