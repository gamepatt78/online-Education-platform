package com.learnspace.backend.repository;

import java.util.Optional;

import com.learnspace.backend.entity.Admission;
import org.springframework.data.repository.Repository;

public interface AdmissionRepository extends Repository<Admission, Integer> {
    Optional<Admission> findById(Integer id);
}
