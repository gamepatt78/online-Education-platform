package com.learnspace.backend.service;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.learnspace.backend.dto.AuthDtos.LoginRequest;
import com.learnspace.backend.dto.AuthDtos.RegistrationRequest;
import com.learnspace.backend.exception.ApiException;
import com.learnspace.backend.repository.UserRepository;
import com.learnspace.backend.security.AuthPasswordEncoder;
import com.learnspace.backend.security.JwtService;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

@ExtendWith(MockitoExtension.class)
class AuthServiceTest {

    @Mock private UserRepository users;
    @Mock private JwtService jwt;

    @Test
    void sharedPasswordEncoderProducesHashesAcceptedByTheAuthenticationMechanism() {
        String password = UUID.randomUUID() + "Auth!";

        String hash = AuthPasswordEncoder.encode(password);

        org.assertj.core.api.Assertions.assertThat(new BCryptPasswordEncoder(10).matches(password, hash)).isTrue();
    }

    @Test
    void rejectsClosedRegistrationBeforeAccessingUsers() {
        AuthService service = new AuthService(users, jwt, false);
        var request = new RegistrationRequest("Test Student", "test@example.test", "9876543210",
                "2000-02-29", null, "test-password", null, null);

        assertThatThrownBy(() -> service.register(request, false))
                .isInstanceOfSatisfying(ApiException.class, error ->
                        org.assertj.core.api.Assertions.assertThat(error.getStatus()).isEqualTo(HttpStatus.FORBIDDEN));
        verifyNoInteractions(users, jwt);
    }

    @Test
    void unknownAccountDoesNotReceiveToken() {
        AuthService service = new AuthService(users, jwt, true);
        when(users.findFirstByEmailIgnoreCaseOrderByIdAsc("missing@example.test")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.login(new LoginRequest(" MISSING@EXAMPLE.TEST ", "password"), false))
                .isInstanceOfSatisfying(ApiException.class, error ->
                        org.assertj.core.api.Assertions.assertThat(error.getStatus()).isEqualTo(HttpStatus.UNAUTHORIZED));
        verifyNoInteractions(jwt);
    }
}
