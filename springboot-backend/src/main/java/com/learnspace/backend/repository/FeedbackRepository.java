package com.learnspace.backend.repository;

import java.util.Optional;

import com.learnspace.backend.entity.Feedback;
import org.springframework.data.repository.Repository;

public interface FeedbackRepository extends Repository<Feedback, Integer> {
    Optional<Feedback> findById(Integer id);
}
