package com.learnspace.backend.repository;

import java.util.Optional;

import com.learnspace.backend.entity.User;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface UserRepository extends JpaRepository<User, Integer> {
    @Query(value = "SELECT * FROM users WHERE lower(email) = lower(:email) ORDER BY id LIMIT 1", nativeQuery = true)
    Optional<User> findFirstByEmailIgnoreCaseOrderByIdAsc(String email);
}
