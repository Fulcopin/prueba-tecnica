package com.example.demo.exception;

public class GmailNotConfiguredException extends RuntimeException {
    public GmailNotConfiguredException(String message) {
        super(message);
    }
}
