package com.example.demo.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class StockQuestion {

    @NotNull(message = "productId es requerido")
    private Long productId;

    @Min(value = 1, message = "quantity debe ser al menos 1")
    private Integer quantity;

    @NotBlank(message = "La pregunta es requerida")
    @Size(max = 500, message = "La pregunta no puede superar 500 caracteres")
    private String question;
}
