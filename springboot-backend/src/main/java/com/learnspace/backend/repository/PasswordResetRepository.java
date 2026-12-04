package com.learnspace.backend.repository;

import java.util.Optional;

import com.learnspace.backend.entity.PasswordReset;
import org.springframework.data.repository.Repository;

public interface PasswordResetRepository extends Repository<PasswordReset, Integer> {
    Optional<PasswordReset> findById(Integer id);
}
