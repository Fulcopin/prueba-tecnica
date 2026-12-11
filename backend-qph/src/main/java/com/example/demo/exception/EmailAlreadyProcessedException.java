package com.example.demo.exception;

public class EmailAlreadyProcessedException extends RuntimeException {
    public EmailAlreadyProcessedException(String message) {
        super(message);
    }
}
