package com.learnspace.backend.repository;

import java.util.Optional;

import com.learnspace.backend.entity.Exam;
import org.springframework.data.repository.Repository;

public interface ExamRepository extends Repository<Exam, Integer> {
    Optional<Exam> findById(Integer id);
}
