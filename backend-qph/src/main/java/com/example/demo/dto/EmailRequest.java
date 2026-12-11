package com.example.demo.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class EmailRequest {

    @NotBlank(message = "El remitente es requerido")
    @Email(message = "El remitente no es un correo válido")
    @Size(max = 255)
    private String sender;

    @Size(max = 255)
    private String subject;

    @NotBlank(message = "El cuerpo es requerido")
    @Size(max = 5000)
    private String body;
}
