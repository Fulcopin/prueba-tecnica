package com.example.demo.exception;

import org.springframework.http.HttpStatus;

/**
 * Error al comunicarse con el gateway FastAPI/Groq.
 */
public class AiGatewayException extends RuntimeException {

    private final HttpStatus status;

    public AiGatewayException(HttpStatus status, String message) {
        super(message);
        this.status = status;
    }

    public HttpStatus getStatus() {
        return status;
    }
}
