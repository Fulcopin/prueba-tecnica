package com.example.demo.controller;

import com.example.demo.dto.StockAnswer;
import com.example.demo.dto.StockQuestion;
import com.example.demo.service.StockAssistantService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/ai/stock")
@RequiredArgsConstructor
public class StockAssistantController {

    private final StockAssistantService stockAssistantService;

    @PostMapping("/ask")
    public ResponseEntity<StockAnswer> ask(@Valid @RequestBody StockQuestion request) {
        return ResponseEntity.ok(stockAssistantService.ask(request));
    }
}
