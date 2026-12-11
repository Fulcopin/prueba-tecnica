package com.example.demo.exception;

/**
 * Se lanza cuando la cantidad solicitada supera el stock disponible.
 * El manejador global la traduce a HTTP 409.
 */
public class InsufficientStockException extends RuntimeException {

    public InsufficientStockException(String message) {
        super(message);
    }
}
