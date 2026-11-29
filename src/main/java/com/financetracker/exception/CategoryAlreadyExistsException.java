package com.financetracker.exception;

/** A category with the same name and type already exists for this user (or as a default). */
public class CategoryAlreadyExistsException extends RuntimeException {
    public CategoryAlreadyExistsException(String message) {
        super(message);
    }
}
