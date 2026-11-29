package com.financetracker.exception;

/** Generic 400 for a request that is well-formed but breaks a business rule. */
public class InvalidRequestException extends RuntimeException {
    public InvalidRequestException(String message) {
        super(message);
    }
}
