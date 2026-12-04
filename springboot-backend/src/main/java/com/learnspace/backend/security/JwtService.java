package com.learnspace.backend.security;

import com.learnspace.backend.entity.User;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtParser;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.MalformedJwtException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

@Service
public class JwtService {

    private final SecretKey key;
    private final JwtParser parser;
    private final Duration expiration;

    public JwtService(@Value("${learnspace.security.jwt.secret}") String secret,
                      @Value("${learnspace.security.jwt.expiration}") Duration expiration) {
        byte[] bytes = secret.getBytes(StandardCharsets.UTF_8);
        if (secret.isBlank() || bytes.length < 32 || expiration.getSeconds() < 1) {
            throw new IllegalArgumentException("JWT_SECRET must contain at least 32 UTF-8 bytes and expiration must be positive.");
        }
        this.key = new SecretKeySpec(bytes, "HmacSHA256");
        this.parser = Jwts.parser().verifyWith(key).sig().clear().add(Jwts.SIG.HS256).and().build();
        this.expiration = expiration;
    }

    public String issue(User user) {
        Instant now = Instant.now();
        return Jwts.builder()
                .header().type("JWT").and()
                .claim("id", user.getId())
                .claim("email", user.getEmail())
                .claim("role", user.getRole())
                .claim("name", user.getName())
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plus(expiration)))
                .signWith(key, Jwts.SIG.HS256)
                .compact();
    }

    Claims verify(String token) {
        Claims claims = parser.parseSignedClaims(token).getPayload();
        if (claims.getExpiration() == null) {
            throw new MalformedJwtException("JWT expiration is required.");
        }
        return claims;
    }
}
