package com.learnspace.backend.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnspace.backend.dto.AuthDtos.ErrorResponse;
import com.learnspace.backend.entity.User;
import com.learnspace.backend.repository.UserRepository;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

final class JwtAuthenticationFilter extends OncePerRequestFilter {

    private static final Logger LOGGER = LoggerFactory.getLogger(JwtAuthenticationFilter.class);
    private static final Set<String> ROLES = Set.of("student", "teacher", "admin");

    private final UserRepository users;
    private final JwtService jwt;
    private final ObjectMapper json;

    JwtAuthenticationFilter(UserRepository users, JwtService jwt, ObjectMapper json) {
        this.users = users;
        this.jwt = jwt;
        this.json = json;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return "OPTIONS".equals(request.getMethod()) || SecurityConfiguration.PUBLIC_ADMIN_LOGIN.matches(request)
                || SecurityConfiguration.ROLE_ROUTES.keySet().stream()
                        .noneMatch(matcher -> matcher.matches(request));
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String header = request.getHeader(HttpHeaders.AUTHORIZATION);
        String token = header != null && header.startsWith("Bearer ") ? header.substring(7) : header;
        if (token == null || token.isBlank()) {
            reject(json, response, 401, "Access denied. No token provided.");
            return;
        }

        String email;
        String role;
        int id;
        try {
            Claims claims = jwt.verify(token);
            email = claims.get("email", String.class);
            role = claims.get("role", String.class);
            id = Integer.parseInt(String.valueOf(claims.get("id")));
        } catch (JwtException | IllegalArgumentException exception) {
            reject(json, response, 403, "Invalid or expired token.");
            return;
        }

        User user;
        try {
            user = email == null ? null : users.findFirstByEmailIgnoreCaseOrderByIdAsc(email).orElse(null);
        } catch (DataAccessException exception) {
            LOGGER.error("Token account validation failed ({})", exception.getClass().getSimpleName());
            reject(json, response, 500, "Unable to verify the account.");
            return;
        }
        if (user == null || user.getId() != id || Boolean.FALSE.equals(user.getIsActive()) || user.getRole() == null
                || !ROLES.contains(user.getRole()) || !user.getRole().equalsIgnoreCase(role)) {
            reject(json, response, 401, "Account is unavailable or its access has changed.");
            return;
        }

        var authority = new SimpleGrantedAuthority("ROLE_" + user.getRole().toUpperCase(Locale.ROOT));
        var principal = new AccountPrincipal(user.getId(), user.getEmail(), user.getName(), user.getRole());
        var context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(principal, null, List.of(authority)));
        SecurityContextHolder.setContext(context);
        chain.doFilter(request, response);
    }

    static void reject(ObjectMapper json, HttpServletResponse response, int status, String message) throws IOException {
        response.setStatus(status);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        json.writeValue(response.getOutputStream(), new ErrorResponse(false, message));
    }

}
