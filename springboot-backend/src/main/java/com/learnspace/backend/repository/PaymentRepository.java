package com.learnspace.backend.repository;

import java.util.List;
import java.util.Optional;

import com.learnspace.backend.entity.Payment;
import org.springframework.data.repository.Repository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface PaymentRepository extends Repository<Payment, Integer> {
    Optional<Payment> findById(Integer id);

    @Query(value = """
            SELECT * FROM payments
            WHERE user_id = :userId
            ORDER BY created_at DESC NULLS LAST, id DESC
            """, nativeQuery = true)
    List<Payment> findForStudent(@Param("userId") Integer userId);
}
