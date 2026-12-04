package com.learnspace.backend.security;

/** The current PostgreSQL account, reloaded after JWT validation. */
public record AccountPrincipal(int id, String email, String name, String role) {
}
