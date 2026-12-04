package com.learnspace.backend.repository;

import java.util.Optional;

import com.learnspace.backend.entity.Category;
import org.springframework.data.repository.Repository;

public interface CategoryRepository extends Repository<Category, Integer> {
    Optional<Category> findById(Integer id);
}
