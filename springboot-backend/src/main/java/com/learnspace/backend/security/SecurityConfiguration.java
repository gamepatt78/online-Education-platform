package com.learnspace.backend.security;

import java.util.List;
import java.util.Map;
import java.util.Locale;
import java.util.stream.Collectors;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnspace.backend.repository.UserRepository;
import jakarta.servlet.DispatcherType;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.AnonymousAuthenticationFilter;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

@Configuration
public class SecurityConfiguration {

    static final PathPatternRequestMatcher PUBLIC_ADMIN_LOGIN =
            PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.POST, "/api/admin/login");
    static final Map<PathPatternRequestMatcher, String> ROLE_ROUTES = Map.of(
            "/api/students/**", "student",
            "/api/teachers/**", "teacher",
            "/api/admin/**", "admin",
            "/api/logs", "admin",
            "/api/logs/images/**", "admin",
            "/api/log", "student",
            "/monitor-event", "student",
            "/api/feedback", "student",
            "/submit-feedback", "student").entrySet().stream().collect(Collectors.toUnmodifiableMap(
                    entry -> PathPatternRequestMatcher.withDefaults().matcher(entry.getKey()), Map.Entry::getValue));

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http, UserRepository users, JwtService jwt,
                                            ObjectMapper json) throws Exception {
        return http
                .csrf(csrf -> csrf.disable())
                .cors(Customizer.withDefaults())
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .addFilterBefore(new JwtAuthenticationFilter(users, jwt, json), AnonymousAuthenticationFilter.class)
                .exceptionHandling(errors -> errors
                        .authenticationEntryPoint((request, response, exception) ->
                                JwtAuthenticationFilter.reject(json, response, 403, "Access denied."))
                        .accessDeniedHandler((request, response, exception) -> {
                            String requiredRole = ROLE_ROUTES.entrySet().stream()
                                    .filter(entry -> entry.getKey().matches(request))
                                    .map(Map.Entry::getValue).findFirst().orElse(null);
                            JwtAuthenticationFilter.reject(json, response, 403, requiredRole == null
                                    ? "Access denied." : "Access denied. Requires one of roles: [" + requiredRole + "]");
                        }))
                .authorizeHttpRequests(authorize -> {
                    authorize
                        .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                        .requestMatchers(
                                "/actuator/health",
                                "/actuator/health/**",
                                "/actuator/info",
                                "/v3/api-docs/**",
                                "/swagger-ui/**",
                                "/swagger-ui.html"
                        ).permitAll()
                        .requestMatchers(HttpMethod.OPTIONS, "/**").permitAll()
                        .requestMatchers(PUBLIC_ADMIN_LOGIN).permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/auth/register", "/register",
                                "/api/auth/register-teacher", "/api/auth/login", "/login",
                                "/api/auth/forgot-password", "/forgot-password",
                                "/api/admission", "/submit-admission").permitAll();
                    ROLE_ROUTES.forEach((matcher, role) ->
                            authorize.requestMatchers(matcher).hasRole(role.toUpperCase(Locale.ROOT)));
                    authorize.anyRequest().denyAll();
                })
                .build();
    }

    @Bean
    CorsConfigurationSource corsConfigurationSource(
            @Value("${learnspace.cors.allowed-origins}") List<String> allowedOrigins) {
        if (allowedOrigins.isEmpty()
                || allowedOrigins.stream().anyMatch(origin -> origin.isBlank() || origin.equals("*"))) {
            throw new IllegalStateException("CORS origins must be a non-empty list of explicit origins.");
        }

        CorsConfiguration configuration = new CorsConfiguration();
        configuration.setAllowedOrigins(allowedOrigins);
        configuration.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        configuration.setAllowedHeaders(List.of("Authorization", "Content-Type", "Accept"));
        configuration.setExposedHeaders(List.of("Location"));
        configuration.setAllowCredentials(false);

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", configuration);
        return source;
    }
}
