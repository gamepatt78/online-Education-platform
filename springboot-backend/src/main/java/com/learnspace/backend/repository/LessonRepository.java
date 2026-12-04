package com.learnspace.backend.repository;

import java.util.Optional;

import com.learnspace.backend.entity.Lesson;
import org.springframework.data.repository.Repository;

public interface LessonRepository extends Repository<Lesson, Integer> {
    Optional<Lesson> findById(Integer id);
}
