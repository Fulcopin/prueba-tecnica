package com.example.demo.controller;

import com.example.demo.dto.OrderDTO;
import com.example.demo.entity.Order;
import com.example.demo.service.EmailAgentService;
import com.example.demo.service.OrderService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/orders")
@RequiredArgsConstructor
public class OrderController {

    private final OrderService orderService;
    private final EmailAgentService emailAgentService;

    @GetMapping
    public ResponseEntity<List<OrderDTO>> list(
            @RequestParam(required = false) String status) {
        return ResponseEntity.ok(orderService.list(status));
    }

    @GetMapping("/{id}")
    public ResponseEntity<OrderDTO> find(@PathVariable Long id) {
        return ResponseEntity.ok(orderService.find(id));
    }

    @PostMapping("/{id}/approve")
    public ResponseEntity<OrderDTO> approve(@PathVariable Long id) {
        Order order = orderService.getEntity(id);
        if (order.getEmailId() == null) {
            throw new IllegalStateException("La orden no tiene correo asociado.");
        }
        emailAgentService.approve(order.getEmailId());
        return ResponseEntity.ok(orderService.find(id));
    }

    @PostMapping("/{id}/reject")
    public ResponseEntity<OrderDTO> reject(@PathVariable Long id) {
        Order order = orderService.getEntity(id);
        if (order.getEmailId() == null) {
            throw new IllegalStateException("La orden no tiene correo asociado.");
        }
        emailAgentService.reject(order.getEmailId());
        return ResponseEntity.ok(orderService.find(id));
    }
}
