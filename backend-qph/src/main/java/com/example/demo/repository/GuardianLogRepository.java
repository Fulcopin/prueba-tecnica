package com.example.demo.repository;

import com.example.demo.entity.GuardianLog;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface GuardianLogRepository extends JpaRepository<GuardianLog, Long> {

    List<GuardianLog> findAllByOrderByIdDesc(org.springframework.data.domain.Pageable pageable);
}
