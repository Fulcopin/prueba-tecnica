package com.example.demo.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class StockAnswer {

    private String answer;
    private String model;
    private AiUsage usage;

    private Long productId;
    private String productName;
    private Integer stock;
    private BigDecimal unitPrice;
}
