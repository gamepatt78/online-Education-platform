package com.learnspace.backend.security;

import java.util.Objects;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

public final class AuthPasswordEncoder {

    private static final BCryptPasswordEncoder ENCODER = new BCryptPasswordEncoder(10);

    private AuthPasswordEncoder() {
    }

    public static String encode(CharSequence rawPassword) {
        return ENCODER.encode(Objects.requireNonNull(rawPassword, "rawPassword"));
    }
}
