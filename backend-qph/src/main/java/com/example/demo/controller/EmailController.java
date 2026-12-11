package com.example.demo.controller;

import com.example.demo.dto.EmailDTO;
import com.example.demo.dto.EmailRequest;
import com.example.demo.service.EmailAgentService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/emails")
@RequiredArgsConstructor
public class EmailController {

    private final EmailAgentService emailAgentService;

    @GetMapping
    public ResponseEntity<List<EmailDTO>> list(
            @RequestParam(defaultValue = "50") int limit) {
        return ResponseEntity.ok(emailAgentService.list(limit));
    }

    @GetMapping("/config")
    public ResponseEntity<Map<String, Object>> config() {
        return ResponseEntity.ok(emailAgentService.config());
    }

    @GetMapping("/gmail/status")
    public ResponseEntity<Map<String, Object>> gmailStatus() {
        return ResponseEntity.ok(emailAgentService.gmailStatus());
    }

    @PostMapping("/sync")
    public ResponseEntity<Map<String, Object>> sync(
            @RequestParam(defaultValue = "10") int limit) {
        return ResponseEntity.ok(emailAgentService.sync(limit));
    }

    @PostMapping("/simulate")
    public ResponseEntity<EmailDTO> simulate(@Valid @RequestBody EmailRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(emailAgentService.simulate(request));
    }

    @PostMapping("/{id}/process")
    public ResponseEntity<EmailDTO> process(@PathVariable Long id) {
        return ResponseEntity.ok(emailAgentService.process(id));
    }

    @PostMapping("/{id}/approve")
    public ResponseEntity<EmailDTO> approve(@PathVariable Long id) {
        return ResponseEntity.ok(emailAgentService.approve(id));
    }

    @PostMapping("/{id}/reject")
    public ResponseEntity<EmailDTO> reject(@PathVariable Long id) {
        return ResponseEntity.ok(emailAgentService.reject(id));
    }
}
