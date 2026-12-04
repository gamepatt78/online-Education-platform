package com.learnspace.backend.repository;

import java.util.Optional;

import com.learnspace.backend.entity.Enrollment;
import org.springframework.data.repository.Repository;

public interface EnrollmentRepository extends Repository<Enrollment, Integer> {
    Optional<Enrollment> findById(Integer id);
}
