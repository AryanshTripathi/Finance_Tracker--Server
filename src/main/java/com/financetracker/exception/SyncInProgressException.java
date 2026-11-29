package com.financetracker.exception;

/** A Gmail sync for this user is already running. */
public class SyncInProgressException extends RuntimeException {
    public SyncInProgressException(String message) {
        super(message);
    }
}
