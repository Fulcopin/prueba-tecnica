package com.example.demo.repository;

import com.example.demo.entity.EmailMessage;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface EmailRepository extends JpaRepository<EmailMessage, Long> {

    List<EmailMessage> findAllByOrderByIdDesc(Pageable pageable);

    boolean existsByGmailId(String gmailId);

    long countByStatus(String status);

    @Query("select e.status from EmailMessage e where e.id = :id")
    Optional<String> findStatusById(@Param("id") Long id);
}
