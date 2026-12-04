package com.learnspace.backend.repository;

import java.util.Optional;

import com.learnspace.backend.entity.Course;
import org.springframework.data.repository.Repository;

public interface CourseRepository extends Repository<Course, Integer> {
    Optional<Course> findById(Integer id);
}
