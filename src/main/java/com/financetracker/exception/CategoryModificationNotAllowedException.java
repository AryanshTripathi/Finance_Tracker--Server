package com.financetracker.exception;

/** Default (system) categories are shared and cannot be renamed or deleted. */
public class CategoryModificationNotAllowedException extends RuntimeException {
    public CategoryModificationNotAllowedException(String message) {
        super(message);
    }
}
