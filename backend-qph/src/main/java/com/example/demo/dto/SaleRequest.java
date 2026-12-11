package com.example.demo.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class SaleRequest {

    @NotNull(message = "productId es requerido")
    @Positive(message = "productId debe ser positivo")
    private Long productId;

    @NotNull(message = "quantity es requerido")
    @Min(value = 1, message = "quantity debe ser al menos 1")
    private Integer quantity;
}
