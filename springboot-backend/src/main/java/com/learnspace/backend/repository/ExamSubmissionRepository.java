package com.learnspace.backend.repository;

import java.util.Optional;

import com.learnspace.backend.entity.ExamSubmission;
import org.springframework.data.repository.Repository;

public interface ExamSubmissionRepository extends Repository<ExamSubmission, Integer> {
    Optional<ExamSubmission> findById(Integer id);
}
