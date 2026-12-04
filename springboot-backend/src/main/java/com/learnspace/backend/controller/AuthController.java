package com.learnspace.backend.controller;

import com.learnspace.backend.dto.AuthDtos.AuthResponse;
import com.learnspace.backend.dto.AuthDtos.LoginRequest;
import com.learnspace.backend.dto.AuthDtos.RegistrationRequest;
import com.learnspace.backend.exception.ApiException;
import com.learnspace.backend.service.AuthService;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class AuthController {

    private final AuthService auth;

    public AuthController(AuthService auth) {
        this.auth = auth;
    }

    @PostMapping({"/api/auth/register", "/register"})
    @ResponseStatus(HttpStatus.CREATED)
    AuthResponse register(@RequestBody RegistrationRequest request) {
        return auth.register(request, false);
    }

    @PostMapping("/api/auth/register-teacher")
    @ResponseStatus(HttpStatus.CREATED)
    AuthResponse registerTeacher(@RequestBody RegistrationRequest request) {
        return auth.register(request, true);
    }

    @PostMapping({"/api/auth/login", "/login"})
    AuthResponse login(@RequestBody LoginRequest request) {
        return auth.login(request, false);
    }

    @PostMapping("/api/admin/login")
    AuthResponse adminLogin(@RequestBody LoginRequest request) {
        return auth.login(request, true);
    }

    @PostMapping({"/api/auth/forgot-password", "/forgot-password"})
    void forgotPassword() {
        throw new ApiException(HttpStatus.NOT_IMPLEMENTED,
                "Password reset is unavailable because email delivery is not configured.");
    }
}
