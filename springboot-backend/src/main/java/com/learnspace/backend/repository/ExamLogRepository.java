package com.learnspace.backend.repository;

import java.util.Optional;

import com.learnspace.backend.entity.ExamLog;
import org.springframework.data.repository.Repository;

public interface ExamLogRepository extends Repository<ExamLog, Integer> {
    Optional<ExamLog> findById(Integer id);
}
