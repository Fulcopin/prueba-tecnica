package com.example.demo.repository;

import com.example.demo.entity.Order;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface OrderRepository extends JpaRepository<Order, Long> {

    Optional<Order> findByEmailId(Long emailId);

    List<Order> findAllByOrderByIdDesc();

    List<Order> findByStatusOrderByIdDesc(String status);
}
