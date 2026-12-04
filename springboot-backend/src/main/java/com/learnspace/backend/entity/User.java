package com.learnspace.backend.entity;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "users")
public class User {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @Column(name = "uuid", unique = true, insertable = false, updatable = false)
    private UUID uuid;

    @Column(name = "name", length = 100, nullable = false)
    private String name;

    @Column(name = "email", length = 255, nullable = false, unique = true)
    private String email;

    @Column(name = "password_hash", length = 255, nullable = false)
    private String passwordHash;

    @Column(name = "phone", length = 25)
    private String phone;

    @Column(name = "dob")
    private LocalDate dob;

    @Column(name = "designation", length = 100)
    private String designation;

    @Column(name = "role", length = 20)
    private String role;

    @Column(name = "avatar_url", length = 255, insertable = false, updatable = false)
    private String avatarUrl;

    @Column(name = "is_active")
    private Boolean isActive;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "qualifications", nullable = false, columnDefinition = "jsonb")
    private JsonNode qualifications;

    @Column(name = "created_at", insertable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", insertable = false, updatable = false)
    private Instant updatedAt;

    protected User() {
    }

    public User(String name, String email, String passwordHash, String phone, LocalDate dob,
                String designation, String role, boolean active, JsonNode qualifications) {
        this.name = name;
        this.email = email;
        this.passwordHash = passwordHash;
        this.phone = phone;
        this.dob = dob;
        this.designation = designation;
        this.role = role;
        this.isActive = active;
        this.qualifications = qualifications;
    }

    public Integer getId() {
        return id;
    }

    public UUID getUuid() {
        return uuid;
    }

    public String getName() {
        return name;
    }

    public String getEmail() {
        return email;
    }

    public String getPasswordHash() {
        return passwordHash;
    }

    public String getPhone() {
        return phone;
    }

    public LocalDate getDob() {
        return dob;
    }

    public String getDesignation() {
        return designation;
    }

    public String getRole() {
        return role;
    }

    public String getAvatarUrl() {
        return avatarUrl;
    }

    public Boolean getIsActive() {
        return isActive;
    }

    public JsonNode getQualifications() {
        return qualifications;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public void updateProfile(String name, String phone, LocalDate dob, String designation) {
        this.name = name;
        this.phone = phone;
        this.dob = dob;
        this.designation = designation;
    }

    public void updateActiveStatus(boolean active) {
        this.isActive = active;
    }
}
